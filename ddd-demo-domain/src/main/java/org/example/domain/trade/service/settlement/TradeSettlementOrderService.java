package org.example.domain.trade.service.settlement;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.example.domain.trade.model.aggregate.GroupBuyTeamSettlementAggregate;
import org.example.domain.trade.model.entity.GroupBuyTeamEntity;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradePaySettlementEntity;
import org.example.domain.trade.model.entity.TradePaySuccessEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.domain.trade.model.entity.UserEntity;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;
import org.example.domain.trade.model.valobj.NotifyConfigVO;
import org.example.domain.trade.model.valobj.NotifyTypeEnumVO;
import org.example.domain.trade.model.valobj.TaskNotifyCategoryEnumVO;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.domain.trade.service.ITradeSettlementOrderService;
import org.example.domain.trade.service.ITradeTaskService;
import org.example.domain.trade.service.settlement.factory.TradeSettlementRuleFilterFactory;
import org.example.types.common.Constants;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 拼团交易结算服务
 * <p>
 * 与锁单服务 {@code TradeLockOrderService} 对称，按子包区分职责：
 * lock 管「下单占位」，settlement 管「支付成功后的结算」。
 * </p>
 */
@Slf4j
@Service
public class TradeSettlementOrderService implements ITradeSettlementOrderService {

    @Resource
    private ITradeRepository repository;

    /**
     * 结算规则过滤链：渠道黑名单 → 外部交易单号 → 有效期可结算 → 结束节点
     */
    @Resource
    private TradeSettlementRuleFilterFactory tradeSettlementRuleFilterFactory;

    /**
     * 成团回调任务服务：结算成功后立即回调一次
     */
    @Resource
    private ITradeTaskService tradeTaskService;

    /**
     * 线程池：承载成团回调的立即触发，不阻塞结算主流程
     */
    @Resource
    private ThreadPoolExecutor threadPoolExecutor;

    @Override
    // 事务超时 5s：结算链路比锁单长（规则链 + 明细更新 + 人数累加 + 团置完成 + 写 notify_task），
    // 500ms 偏紧，DB 稍有抖动就会超时回滚，导致已支付的订单没结算
    @Transactional(timeout = 5000, rollbackFor = Exception.class)
    public TradePaySettlementEntity settlementMarketPayOrder(TradePaySuccessEntity tradePaySuccessEntity) throws Exception {
        log.info("拼团交易-支付订单结算:{} outTradeNo:{}",
                tradePaySuccessEntity.getUserId(), tradePaySuccessEntity.getOutTradeNo());

        // ---------- 1~3. 结算规则责任链：渠道黑名单 → 外部交易单号 → 有效期可结算 ----------
        TradeSettlementRuleCommandEntity ruleCommand = TradeSettlementRuleCommandEntity.builder()
                .source(tradePaySuccessEntity.getSource())
                .channel(tradePaySuccessEntity.getChannel())
                .userId(tradePaySuccessEntity.getUserId())
                .outTradeNo(tradePaySuccessEntity.getOutTradeNo())
                .outTradeTime(tradePaySuccessEntity.getOutTradeTime())
                .build();
        DynamicContext dynamicContext = new DynamicContext();
        TradeSettlementRuleFilterBackEntity ruleFilterBack =
                tradeSettlementRuleFilterFactory.getLogicLink().apply(ruleCommand, dynamicContext);
        if (null == ruleFilterBack) {
            log.error("拼团结算失败-规则链未返回结算结果 userId:{} outTradeNo:{}",
                    tradePaySuccessEntity.getUserId(), tradePaySuccessEntity.getOutTradeNo());
            throw new AppException(ResponseCode.E0108.getCode(), ResponseCode.E0108.getInfo());
        }
        // ---------- 4. 组装成团结算聚合 ----------
        // 一次结算的完整快照：谁付的款 + 付的是哪个团 + 哪笔外部交易单支付成功了。
        // 后续落库与回调一律从聚合取数，避免同一个值在方法里散落多处、彼此不一致。
        GroupBuyTeamSettlementAggregate aggregate = buildSettlementAggregate(tradePaySuccessEntity, ruleFilterBack);
        String teamId = aggregate.getGroupBuyTeamEntity().getTeamId();

        // ---------- 5. 结算落库：明细置完成（幂等）→ 团完成人数 +1 → 满员则团置完成 ----------
        int detailRows = repository.updateOrderStatus2Complete(aggregate.getUserEntity().getUserId(),
                aggregate.getTradePaySuccessEntity().getOutTradeNo(),
                aggregate.getTradePaySuccessEntity().getOutTradeTime());
        if (1 != detailRows) {
            // 明细已不是初始态 → 已结算过，幂等返回，不重复累加团完成人数
            log.info("拼团结算-明细已处于结算态，幂等返回 userId:{} outTradeNo:{}",
                    tradePaySuccessEntity.getUserId(), tradePaySuccessEntity.getOutTradeNo());
            return buildSettlementResult(aggregate);
        }
        repository.updateAddCompleteCount(teamId);
        int teamRows = repository.updateTeamStatus2Complete(teamId);
        if (1 == teamRows) {
            log.info("拼团结算-拼团完成 teamId:{}", teamId);
            // 本地消息表（Outbox）：与「团置完成」同事务写入，
            // 保证状态翻转成功就一定有回调任务，不存在「团已成但没人通知」的中间态。
            NotifyTaskEntity notifyTask = this.writeNotifyTask(aggregate);
            // 立即回调：不等定时任务，把成团通知时延从小时级压到毫秒级；
            // 失败也不影响主流程，notify_task 里的重试态会由定时任务兜底补偿。
            this.triggerNotifyAfterCommit(notifyTask);
        }

        // ---------- 6. 返回结算信息 ----------
        return buildSettlementResult(aggregate);
    }

    /**
     * 组装成团结算聚合：把规则链产出的团信息与支付成功信息收敛成一次结算的完整快照
     * <p>
     * 聚合是本次结算的一致性边界——团状态、人数、支付单必须来自同一次规则链试算，
     * 散着传参容易出现「团人数取自链上、支付单取自入参」这种跨时点混用。
     * </p>
     */
    private GroupBuyTeamSettlementAggregate buildSettlementAggregate(
            TradePaySuccessEntity tradePaySuccessEntity,
            TradeSettlementRuleFilterBackEntity ruleFilterBack) {
        // 团维度：现在是什么状态、还差几个人、要不要通知
        GroupBuyTeamEntity team = GroupBuyTeamEntity.builder()
                .teamId(ruleFilterBack.getTeamId())
                .activityId(ruleFilterBack.getActivityId())
                .targetCount(ruleFilterBack.getTargetCount())
                .completeCount(ruleFilterBack.getCompleteCount())
                .lockCount(ruleFilterBack.getLockCount())
                .status(convertTeamStatus(ruleFilterBack.getStatus()))
                .validStartTime(ruleFilterBack.getStartTime())
                .validEndTime(ruleFilterBack.getEndTime())
                // 回调配置：方式与地址来自团表记录，MQ 目的地同样来自团表读出时注入的值
                .notifyConfigVO(NotifyConfigVO.builder()
                        .notifyType(convertNotifyType(ruleFilterBack.getNotifyType()))
                        .notifyUrl(ruleFilterBack.getNotifyUrl())
                        .notifyMQ(ruleFilterBack.getNotifyMQ())
                        .build())
                .build();

        return GroupBuyTeamSettlementAggregate.builder()
                .userEntity(UserEntity.builder().userId(tradePaySuccessEntity.getUserId()).build())
                .groupBuyTeamEntity(team)
                .tradePaySuccessEntity(tradePaySuccessEntity)
                .build();
    }

    /**
     * 团状态转换：库里的整数状态转成领域枚举
     */
    private GroupBuyOrderEnumVO convertTeamStatus(Integer status) {
        if (null == status) {
            return null;
        }
        return GroupBuyOrderEnumVO.valueOf(status);
    }

    /**
     * 回调方式转换：团表未记录时兜底 HTTP（历史数据兼容）
     */
    private NotifyTypeEnumVO convertNotifyType(String notifyType) {
        if (StringUtils.isBlank(notifyType)) {
            return NotifyTypeEnumVO.HTTP;
        }
        return NotifyTypeEnumVO.valueOf(notifyType);
    }

    /**
     * 写入回调任务（本地消息表）
     * <p>
     * 只在「团刚刚被顶满完成」的那一次调用方写入，因此每个团只会产生一条回调任务。
     * </p>
     *
     * @return 写入的回调任务，供立即回调使用
     */
    private NotifyTaskEntity writeNotifyTask(GroupBuyTeamSettlementAggregate aggregate) {
        GroupBuyTeamEntity team = aggregate.getGroupBuyTeamEntity();
        String teamId = team.getTeamId();
        // 回调参数：团 ID + 团内已完成订单的外部交易单号列表
        List<String> outTradeNoList = repository.queryGroupBuyCompleteOrderOutTradeNoListByTeamId(teamId);
        Map<String, Object> parameter = new HashMap<>();
        parameter.put("teamId", teamId);
        parameter.put("outTradeNoList", outTradeNoList);

        // 回调方式沿用建团时记录的回调方式，团表未记录时兜底 HTTP
        NotifyConfigVO notifyConfig = team.getNotifyConfigVO();
        NotifyTypeEnumVO notifyType = notifyConfig.getNotifyType();
        boolean isMQ = NotifyTypeEnumVO.MQ == notifyType;

        NotifyTaskEntity notifyTask = NotifyTaskEntity.builder()
                .activityId(team.getActivityId())
                .teamId(teamId)
                .notifyCategory(TaskNotifyCategoryEnumVO.TRADE_SETTLEMENT.getCode())
                .notifyType(notifyType.getCode())
                // 回调地址与目的地二选一：HTTP 用地址，MQ 用目的地（topic:tag）
                .notifyUrl(isMQ ? null : notifyConfig.getNotifyUrl())
                .notifyMQ(isMQ ? notifyConfig.getNotifyMQ() : null)
                .notifyCount(0)
                .notifyStatus(0)
                // 乐观锁版本号初值 0：回调执行前由数据库 CAS 抢占，抢占时 +1
                .version(0)
                .parameterJson(JSON.toJSONString(parameter))
                // 幂等键：团 ID + 任务种类 + 本次结算的外部交易单号，配合 uq_uuid 唯一索引防重复写入
                .uuid(teamId + Constants.UNDERLINE + TaskNotifyCategoryEnumVO.TRADE_SETTLEMENT.getCode()
                        + Constants.UNDERLINE + aggregate.getTradePaySuccessEntity().getOutTradeNo())
                .build();
        repository.insertNotifyTask(notifyTask);
        log.info("拼团结算-写入回调任务 teamId:{} uuid:{}", teamId, notifyTask.getUuid());
        return notifyTask;
    }

    /**
     * 事务提交后触发成团回调
     * <p>
     * 必须在事务提交之后再回调：回调线程要回写 notify_task 状态，
     * 若在提交前触发，那行 UPDATE 看不到未提交的记录，状态回写会失败，
     * 定时任务会把它当成未完成再回调一次。
     * </p>
     */
    private void triggerNotifyAfterCommit(NotifyTaskEntity notifyTask) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                threadPoolExecutor.execute(() -> {
                    try {
                        Map<String, Integer> result = tradeTaskService.execSettlementNotifyTask(notifyTask);
                        log.info("拼团结算-成团回调完成 uuid:{} result:{}",
                                notifyTask.getUuid(), JSON.toJSONString(result));
                    } catch (Exception e) {
                        // 失败不抛出：任务已落库，定时任务会兜底重试
                        log.error("拼团结算-成团回调失败 uuid:{}", notifyTask.getUuid(), e);
                    }
                });
            }
        });
    }

    /**
     * 组装结算应答：来源、渠道、用户、团、活动、外部交易单号
     */
    private TradePaySettlementEntity buildSettlementResult(GroupBuyTeamSettlementAggregate aggregate) {
        TradePaySuccessEntity paySuccess = aggregate.getTradePaySuccessEntity();
        GroupBuyTeamEntity team = aggregate.getGroupBuyTeamEntity();
        return TradePaySettlementEntity.builder()
                .source(paySuccess.getSource())
                .channel(paySuccess.getChannel())
                .userId(aggregate.getUserEntity().getUserId())
                .teamId(team.getTeamId())
                .activityId(team.getActivityId())
                .outTradeNo(paySuccess.getOutTradeNo())
                .build();
    }

}
