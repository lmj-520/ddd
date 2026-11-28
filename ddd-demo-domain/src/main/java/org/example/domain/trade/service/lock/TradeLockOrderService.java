package org.example.domain.trade.service.lock;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.example.api.dto.LockMarketPayOrderRequestDTO;
import org.example.api.dto.LockMarketPayOrderResponseDTO;
import org.example.api.dto.GroupBuyProgressResponseDTO;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.service.IIndexGroupBuyMarketService;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.TeamStockOccupyVO;
import org.example.domain.trade.model.aggregate.GroupBuyOrderAggregate;
import org.example.domain.trade.model.entity.MarketPayOrderEntity;
import org.example.domain.trade.model.entity.PayActivityEntity;
import org.example.domain.trade.model.entity.PayDiscountEntity;
import org.example.domain.trade.model.entity.TradeLockRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeLockRuleFilterBackEntity;
import org.example.domain.trade.model.entity.UserEntity;
import org.example.domain.trade.model.valobj.NotifyConfigVO;
import org.example.domain.trade.model.valobj.NotifyTypeEnumVO;
import org.example.domain.trade.model.valobj.TeamStockOccupyStatusEnumVO;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.domain.trade.service.lock.factory.TradeLockRuleFilterFactory;
import org.example.domain.trade.service.lock.filter.ActivityUsabilityRuleFilter;
import org.example.domain.trade.service.lock.filter.TeamStockOccupyRuleFilter;
import org.example.domain.trade.service.lock.filter.UserTakeLimitRuleFilter;
import org.example.types.common.Constants;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * 拼团锁单服务
 */
@Slf4j
@Service
public class TradeLockOrderService implements ITradeLockOrderService {

    @Resource
    private ITradeRepository repository;

    /**
     * 营销优惠试算（计算本单原价、优惠与应付金额）
     */
    @Resource
    private IIndexGroupBuyMarketService indexGroupBuyMarketService;

    /**
     * 交易规则过滤链：活动可用性 → 用户限次 → 库存占位
     */
    @Resource
    private TradeLockRuleFilterFactory tradeLockRuleFilterFactory;

    /**
     * 拼团锁单（对外入口）
     * <p>
     * 承担「外部入参 → 领域对象」的编排：幂等拦截、优惠试算、团/人维度组装；
     * 活动可用性、人群参与、限次、团满占位等业务规则由交易规则责任链校验。
     * </p>
     * <p>
     * 事务由本方法开启，内部锁单实现即便自调用不走代理，也运行在本方法的事务内。
     * </p>
     */
    @Override
    @Transactional(timeout = 500, rollbackFor = Exception.class)
    public LockMarketPayOrderResponseDTO lockMarketPayOrder(LockMarketPayOrderRequestDTO requestDTO) throws Exception {
        if (null == requestDTO || StringUtils.isBlank(requestDTO.getUserId())
                || StringUtils.isBlank(requestDTO.getGoodsId())
                || StringUtils.isBlank(requestDTO.getSource())
                || StringUtils.isBlank(requestDTO.getChannel())
                || StringUtils.isBlank(requestDTO.getOutTradeNo())
        ) {
            log.error("拼团锁单失败-参数非法 request:{}", requestDTO);
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), ResponseCode.ILLEGAL_PARAMETER.getInfo());
        }

        // 回调配置解析：平铺 notifyUrl 已由 DTO 兼容 setter 组装成 notifyConfigVO
        NotifyTypeEnumVO notifyType = parseNotifyType(requestDTO.getNotifyConfigVO());
        String notifyUrl = null != requestDTO.getNotifyConfigVO()
                ? requestDTO.getNotifyConfigVO().getNotifyUrl() : null;
        // HTTP 回调必须有回调地址；MQ 回调的目的地在结算时从配置读取，锁单阶段不落库
        if (NotifyTypeEnumVO.HTTP == notifyType && StringUtils.isBlank(notifyUrl)) {
            log.error("拼团锁单失败-HTTP回调缺少回调地址 request:{}", requestDTO);
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), ResponseCode.ILLEGAL_PARAMETER.getInfo());
        }

        // 幂等：外部交易单号已存在且处于初始状态，直接返回原单
        MarketPayOrderEntity existOrder = queryNoPayMarketPayOrderByOutTradeNo(requestDTO.getUserId(),
                requestDTO.getOutTradeNo());
        if (null != existOrder && TradeOrderStatusEnumVO.CREATE.equals(existOrder.getTradeOrderStatusEnumVO())) {
            log.info("拼团锁单-记录已存在 userId:{} outTradeNo:{} orderId:{}",
                    requestDTO.getUserId(), requestDTO.getOutTradeNo(), existOrder.getOrderId());
            return buildLockResponse(existOrder);
        }

        // 优惠试算
        TrialBalanceEntity trialBalance = indexGroupBuyMarketService.indexMarketTrial(MarketProductEntity.builder()
                .userId(requestDTO.getUserId())
                .source(requestDTO.getSource())
                .channel(requestDTO.getChannel())
                .goodsId(requestDTO.getGoodsId())
                .activityId(requestDTO.getActivityId())
                .build());
        if (null == trialBalance) {
            log.error("拼团锁单失败-无生效的拼团活动 userId:{} goodsId:{} activityId:{}",
                    requestDTO.getUserId(), requestDTO.getGoodsId(), requestDTO.getActivityId());
            throw new AppException(ResponseCode.E0002.getCode(), ResponseCode.E0002.getInfo());
        }

        // 活动ID：入参未指定时取本次试算命中的活动
        GroupBuyActivityDiscountVO activityVO = trialBalance.getGroupBuyActivityDiscountVO();
        Long activityId = null != requestDTO.getActivityId()
                ? requestDTO.getActivityId()
                : (null != activityVO ? activityVO.getActivityId() : null);

        // 组装团维度（人维度）并落库
        MarketPayOrderEntity marketPayOrderEntity = lockMarketPayOrder(
                GroupBuyTeamVO.builder()
                        .teamId(requestDTO.getTeamId())
                        .activityId(activityId)
                        .source(requestDTO.getSource())
                        .channel(requestDTO.getChannel())
                        .originalPrice(trialBalance.getOriginalPrice())
                        .deductionPrice(trialBalance.getDeductionPrice())
                        .payPrice(trialBalance.getPayPrice())
                        .notifyType(notifyType.getCode())
                        .notifyUrl(notifyUrl)
                        .build(),
                GroupBuyOrderDetailVO.builder()
                        .userId(requestDTO.getUserId())
                        .goodsId(requestDTO.getGoodsId())
                        .source(requestDTO.getSource())
                        .channel(requestDTO.getChannel())
                        .originalPrice(trialBalance.getOriginalPrice())
                        .deductionPrice(trialBalance.getDeductionPrice())
                        .payPrice(trialBalance.getPayPrice())
                        .outTradeNo(requestDTO.getOutTradeNo())
                        .build(),
                trialBalance);

        return buildLockResponse(marketPayOrderEntity);
    }


    /**
     * 查询用户是否重复下单
     * @param userId     用户ID
     * @param outTradeNo 外部交易单号
     * @return
     */
    @Override
    public MarketPayOrderEntity queryNoPayMarketPayOrderByOutTradeNo(String userId, String outTradeNo) {
        log.info("拼团交易-查询未支付营销订单:{} outTradeNo:{}", userId, outTradeNo);

        GroupBuyOrderDetailVO orderDetail = repository.queryOrderDetailByOutTradeNo(userId, outTradeNo);
        if (null == orderDetail) {
            return null;
        }

        return MarketPayOrderEntity.builder()
                .teamId(orderDetail.getTeamId())
                .orderId(orderDetail.getOrderId())
                .originalPrice(orderDetail.getOriginalPrice())
                .deductionPrice(orderDetail.getDeductionPrice())
                .payPrice(orderDetail.getPayPrice())
                .tradeOrderStatusEnumVO(TradeOrderStatusEnumVO.valueOf(orderDetail.getStatus()))
                .build();
    }

    /**
     * 领域订单 → 对外锁单应答
     */
    private LockMarketPayOrderResponseDTO buildLockResponse(MarketPayOrderEntity marketPayOrderEntity) {
        return LockMarketPayOrderResponseDTO.builder()
                .orderId(marketPayOrderEntity.getOrderId())
                .teamId(marketPayOrderEntity.getTeamId())
                .originalPrice(marketPayOrderEntity.getOriginalPrice())
                .deductionPrice(marketPayOrderEntity.getDeductionPrice())
                .payPrice(marketPayOrderEntity.getPayPrice())
                .tradeOrderStatus(marketPayOrderEntity.getTradeOrderStatusEnumVO().getCode())
                .build();
    }



    @Override
    @Transactional(timeout = 500, rollbackFor = Exception.class)
    public MarketPayOrderEntity lockMarketPayOrder(GroupBuyTeamVO team,
            GroupBuyOrderDetailVO detail, TrialBalanceEntity trialBalance) throws Exception {
        log.info("拼团交易-锁定营销优惠支付订单:{} activityId:{} goodsId:{}",
                detail.getUserId(), team.getActivityId(), detail.getGoodsId());

        // ---------- 1~4. 交易规则责任链：活动可用性 → 用户限次 → 库存占位 ----------
        TradeLockRuleCommandEntity ruleCommand = TradeLockRuleCommandEntity.builder()
                .userId(detail.getUserId())
                .teamId(team.getTeamId())
                .activityId(team.getActivityId())
                .goodsId(detail.getGoodsId())
                .source(detail.getSource())
                .channel(detail.getChannel())
                .originalPrice(detail.getOriginalPrice())
                .deductionPrice(detail.getDeductionPrice())
                .payPrice(detail.getPayPrice())
                .outTradeNo(detail.getOutTradeNo())
                .trialBalance(trialBalance)
                .notifyType(team.getNotifyType())
                .notifyUrl(team.getNotifyUrl())
                .build();
        DynamicContext dynamicContext = new DynamicContext();
        try {
            TradeLockRuleFilterBackEntity ruleFilterBack =
                    tradeLockRuleFilterFactory.getLogicLink().apply(ruleCommand, dynamicContext);
            if (null == ruleFilterBack) {
                log.error("锁单失败-规则链未返回占位结果 userId:{} activityId:{}", detail.getUserId(), team.getActivityId());
                throw new AppException(ResponseCode.E0005.getCode(), ResponseCode.E0005.getInfo());
            }
            // 链上生产、链外消费：活动配置 / 团维度对象 / 已参与次数
            GroupBuyActivityDiscountVO vo = dynamicContext.getData(ActivityUsabilityRuleFilter.ACTIVITY_VO);
            GroupBuyTeamVO chainTeam = dynamicContext.getData(TeamStockOccupyRuleFilter.TEAM);
            Integer userTakeOrderCount = dynamicContext.getData(UserTakeLimitRuleFilter.USER_TAKE_ORDER_COUNT);

            // ---------- 5. 组装支付聚合 ----------
            // 一次支付行为的完整快照：谁在买 + 买的是哪个活动 + 以什么价格成交 + 已参与次数。
            // 后续写库一律从聚合取数，避免同一个值在方法里散落多处、彼此不一致。
            GroupBuyOrderAggregate aggregate = buildOrderAggregate(
                    ruleFilterBack.getTeamId(), vo, chainTeam, detail,
                    trialBalance.getGoodsName(), userTakeOrderCount);
            // 回调配置单独组装：方式与地址来自入参，MQ 目的地锁单阶段不落库
            aggregate.getPayDiscountEntity().setNotifyConfigVO(buildNotifyConfig(team));

            // ---------- 6. 写入拼单明细（人维度） ----------
            String teamId = aggregate.getPayActivityEntity().getTeamId();
            Date currentDate = new Date();
            String orderId = RandomStringUtils.randomNumeric(12);
            detail.setTeamId(teamId);
            detail.setOrderId(orderId);
            detail.setActivityId(aggregate.getPayActivityEntity().getActivityId());
            detail.setOriginalPrice(aggregate.getPayDiscountEntity().getOriginalPrice());
            detail.setDeductionPrice(aggregate.getPayDiscountEntity().getDeductionPrice());
            detail.setPayPrice(aggregate.getPayDiscountEntity().getPayPrice());
            detail.setStatus(TradeOrderStatusEnumVO.CREATE.getCode());
            detail.setStartTime(currentDate);
            detail.setEndTime(deadline(currentDate, aggregate.getPayActivityEntity().getValidTime()));
            // 业务防重ID：活动id_用户id_参与次数累加
            detail.setBizId(aggregate.getPayActivityEntity().getActivityId() + Constants.UNDERLINE
                    + aggregate.getUserEntity().getUserId()
                    + Constants.UNDERLINE + (aggregate.getUserTakeOrderCount() + 1));
            try {
                repository.insertGroupBuyOrderDetail(detail);
            } catch (DuplicateKeyException e) {
                log.error("锁单失败-拼单明细唯一索引冲突 userId:{} orderId:{} bizId:{}",
                        detail.getUserId(), orderId, detail.getBizId());
                throw new AppException(ResponseCode.INDEX_EXCEPTION.getCode(), ResponseCode.INDEX_EXCEPTION.getInfo());
            }

            // ---------- 6. 返回拼单营销订单 ----------
            log.info("拼团交易-锁单成功 userId:{} activityId:{} teamId:{} orderId:{} payPrice:{}",
                    detail.getUserId(), vo.getActivityId(), teamId, orderId, detail.getPayPrice());
            return MarketPayOrderEntity.builder()
                    .teamId(teamId)
                    .orderId(orderId)
                    .originalPrice(detail.getOriginalPrice())
                    .deductionPrice(detail.getDeductionPrice())
                    .payPrice(detail.getPayPrice())
                    .tradeOrderStatusEnumVO(TradeOrderStatusEnumVO.CREATE)
                    .build();
        } catch (Exception e) {
            // 事务即将回滚，数据库 lock_count 不会增加；Redis 上占的号必须同步退回，否则计数只增不减
            releaseTeamStock(dynamicContext);
            throw e;
        }
    }

    /**
     * 退号：把本次锁单在 Redis 上占住的名额还回去
     * <p>
     * 团满与降级在仓储内部已处理或无需退号，这里不再重复退；
     * 新团路径没有占用额外名额，但团记录会随事务回滚消失，Redis 上的团库存要一并清掉。
     * </p>
     */
    private void releaseTeamStock(DynamicContext dynamicContext) {
        TeamStockOccupyVO occupy = dynamicContext.getData(TeamStockOccupyRuleFilter.TEAM_STOCK_OCCUPY);
        if (null == occupy) {
            return;
        }
        if (TeamStockOccupyStatusEnumVO.OCCUPIED == occupy.getStatus()) {
            log.error("锁单失败-释放Redis团库存 activityId:{} teamId:{}",
                    occupy.getActivityId(), occupy.getTeamId());
            repository.releaseTeamStock(occupy.getActivityId(), occupy.getTeamId());
            return;
        }
        if (TeamStockOccupyStatusEnumVO.INIT == occupy.getStatus()) {
            log.error("锁单失败-清理Redis团库存 activityId:{} teamId:{}",
                    occupy.getActivityId(), occupy.getTeamId());
            repository.clearTeamStock(occupy.getActivityId(), occupy.getTeamId());
        }
    }

    @Override
    public GroupBuyProgressVO queryGroupBuyProgress(String teamId) {
        log.info("拼团交易-查询拼单进度:{}", teamId);
        return repository.queryGroupBuyProgress(teamId);
    }

    @Override
    public List<GroupBuyProgressResponseDTO> queryGroupBuyProgressList(Long activityId) {
        log.info("拼团交易-查询可参团小组列表 activityId:{}", activityId);
        List<GroupBuyTeamVO> teamList = repository.queryOpenTeamListByActivityId(activityId);
        if (null == teamList || teamList.isEmpty()) {
            return Collections.emptyList();
        }
        List<GroupBuyProgressResponseDTO> resultList = new ArrayList<>();
        for (GroupBuyTeamVO team : teamList) {
            List<String> memberUserIdList = repository.queryTeamMemberUserIdList(team.getTeamId());
            // 还差人数 = 目标人数 - 已锁单人数（锁单人数含未支付占位，反映真实占位情况）
            int remainCount = null == team.getTargetCount() || null == team.getLockCount()
                    ? 0 : Math.max(team.getTargetCount() - team.getLockCount(), 0);
            resultList.add(GroupBuyProgressResponseDTO.builder()
                    .teamId(team.getTeamId())
                    .targetCount(team.getTargetCount())
                    .lockCount(team.getLockCount())
                    .completeCount(team.getCompleteCount())
                    .remainCount(remainCount)
                    .validTime(team.getValidTime())
                    .memberUserIdList(memberUserIdList)
                    .build());
        }
        return resultList;
    }


    /**
     * 组装支付聚合：把规则链产出的结果收敛成「一次支付行为的完整快照」
     * <p>
     * 聚合是本次交易的一致性边界——用户、活动、价格、已参与次数四者必须来自同一次试算，
     * 散着传参容易出现「价格取自链上、活动 id 取自入参」这种跨时点混用。
     * </p>
     * <p>
     * 价格取值优先级：人维度（明细）优先，为空回落团维度，
     * 与参考实现一致——用户自己填的价格优先于活动配置价。
     * </p>
     */
    private GroupBuyOrderAggregate buildOrderAggregate(String teamId,
            GroupBuyActivityDiscountVO vo, GroupBuyTeamVO chainTeam,
            GroupBuyOrderDetailVO detail, String goodsName, Integer userTakeOrderCount) {
        // 活动约束：几个人成团、拼团窗口有多长
        PayActivityEntity payActivity = PayActivityEntity.builder()
                .teamId(teamId)
                .activityId(vo.getActivityId())
                .activityName(vo.getActivityName())
                .startTime(vo.getStartTime())
                .endTime(vo.getEndTime())
                .validTime(vo.getValidTime())
                .targetCount(vo.getTarget())
                .build();

        // 成交条件：以什么价格成交
        PayDiscountEntity payDiscount = PayDiscountEntity.builder()
                .source(detail.getSource())
                .channel(detail.getChannel())
                .goodsId(detail.getGoodsId())
                .goodsName(goodsName)
                .originalPrice(price(detail.getOriginalPrice(), chainTeam.getOriginalPrice()))
                .deductionPrice(price(detail.getDeductionPrice(), chainTeam.getDeductionPrice()))
                .payPrice(price(detail.getPayPrice(), chainTeam.getPayPrice()))
                .outTradeNo(detail.getOutTradeNo())
                .build();

        return GroupBuyOrderAggregate.builder()
                .userEntity(UserEntity.builder().userId(detail.getUserId()).build())
                .payActivityEntity(payActivity)
                .payDiscountEntity(payDiscount)
                .userTakeOrderCount(userTakeOrderCount)
                .build();
    }

    /**
     * 组装回调配置：方式与地址来自入参，MQ 目的地锁单阶段不落库
     * <p>
     * 锁单阶段只记「用哪种方式通知、通知到哪个地址」，
     * MQ 目的地（topic:tag）在结算时由基础设施层按配置注入。
     * </p>
     */
    private NotifyConfigVO buildNotifyConfig(GroupBuyTeamVO team) {
        NotifyTypeEnumVO notifyType = NotifyTypeEnumVO.HTTP;
        if (null != team.getNotifyType()) {
            notifyType = NotifyTypeEnumVO.valueOf(team.getNotifyType());
        }
        return NotifyConfigVO.builder()
                .notifyType(notifyType)
                .notifyUrl(team.getNotifyUrl())
                .build();
    }

    /**
     * 回调方式解析：外部传字符串（HTTP/MQ），非法值按参数非法处理；未传回调配置默认 HTTP
     */
    private NotifyTypeEnumVO parseNotifyType(LockMarketPayOrderRequestDTO.NotifyConfigVO notifyConfig) {
        if (null == notifyConfig || StringUtils.isBlank(notifyConfig.getNotifyType())) {
            return NotifyTypeEnumVO.HTTP;
        }
        try {
            return NotifyTypeEnumVO.valueOf(notifyConfig.getNotifyType().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.error("拼团锁单失败-回调方式非法 notifyType:{}", notifyConfig.getNotifyType());
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), ResponseCode.ILLEGAL_PARAMETER.getInfo());
        }
    }

    /**
     * 价格取值：优先取人维度（明细）价格，为空时回落团维度价格
     */
    private BigDecimal price(BigDecimal detailPrice, BigDecimal teamPrice) {
        return null != detailPrice ? detailPrice : teamPrice;
    }

    /**
     * 拼单截止时间：当前时间 + 有效时长（分钟）
     */
    private Date deadline(Date currentDate, Integer validTime) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(currentDate);
        if (null != validTime) {
            calendar.add(Calendar.MINUTE, validTime);
        }
        return calendar.getTime();
    }

}
