package org.example.domain.trade.service.refund;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.example.api.dto.RefundMarketPayOrderRequestDTO;
import org.example.api.dto.RefundMarketPayOrderResponseDTO;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.model.valobj.RefundTypeEnumVO;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.domain.trade.service.ITradeRefundOrderService;
import org.example.domain.trade.service.refund.business.IRefundOrderStrategy;
import org.example.domain.trade.service.refund.factory.TradeRefundRuleFilterFactory;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;

/**
 * 拼团退单服务（逆向流程编排）
 * <p>
 * 正向流程是「锁单 → 结算」，这里管的是把正向占用的资源还回去：
 * 团的名额、已完成的人数，以及通知下游做真实退款。
 * </p>
 * <p>
 * 退单分两段：
 * </p>
 * <ol>
 *     <li>同步段（{@link #refundOrder}）：规则链判定退单类型 → 策略落库（明细置退单态 + 团计数回退）→ 写退单消息任务</li>
 *     <li>异步段（{@link #restoreTeamLockStock}）：由退单消息驱动，把 Redis 上的占用名额退回去（幂等）</li>
 * </ol>
 */
@Slf4j
@Service
public class TradeRefundOrderService implements ITradeRefundOrderService {

    @Resource
    private ITradeRepository repository;

    /**
     * 退单规则过滤链：加载订单与团 → 重复退单校验 → 退单执行
     */
    @Resource
    private TradeRefundRuleFilterFactory tradeRefundRuleFilterFactory;

    /**
     * 退单策略：Spring Bean 名与 {@link RefundTypeEnumVO#getStrategy()} 一致，
     * 规则链按退单类型取出对应策略执行。
     */
    @Resource
    private Map<String, IRefundOrderStrategy> refundOrderStrategyMap;

    @Override
    public TradeRefundBehaviorEntity refundOrder(TradeRefundCommandEntity tradeRefundCommandEntity) throws Exception {
        log.info("拼团退单-发起退单 userId:{} outTradeNo:{} source:{} channel:{}",
                tradeRefundCommandEntity.getUserId(), tradeRefundCommandEntity.getOutTradeNo(),
                tradeRefundCommandEntity.getSource(), tradeRefundCommandEntity.getChannel());

        DynamicContext dynamicContext = new DynamicContext();
        TradeRefundBehaviorEntity behavior =
                tradeRefundRuleFilterFactory.getLogicLink().apply(tradeRefundCommandEntity, dynamicContext);
        if (null == behavior) {
            log.error("拼团退单失败-规则链未返回退单结果 userId:{} outTradeNo:{}",
                    tradeRefundCommandEntity.getUserId(), tradeRefundCommandEntity.getOutTradeNo());
            return null;
        }
        log.info("拼团退单-规则链返回 userId:{} orderId:{} behavior:{}",
                behavior.getUserId(), behavior.getOrderId(), behavior.getTradeRefundBehaviorEnum());
        return behavior;
    }

    @Override
    public RefundMarketPayOrderResponseDTO refundMarketPayOrder(RefundMarketPayOrderRequestDTO requestDTO) throws Exception {
        if (null == requestDTO || StringUtils.isBlank(requestDTO.getUserId())
                || StringUtils.isBlank(requestDTO.getOutTradeNo())
                || StringUtils.isBlank(requestDTO.getSource())
                || StringUtils.isBlank(requestDTO.getChannel())
        ) {
            log.error("拼团退单失败-参数非法 request:{}", requestDTO);
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), ResponseCode.ILLEGAL_PARAMETER.getInfo());
        }

        TradeRefundBehaviorEntity behavior = refundOrder(TradeRefundCommandEntity.builder()
                .userId(requestDTO.getUserId())
                .outTradeNo(requestDTO.getOutTradeNo())
                .source(requestDTO.getSource())
                .channel(requestDTO.getChannel())
                .build());
        if (null == behavior) {
            throw new AppException(ResponseCode.UN_ERROR.getCode(), ResponseCode.UN_ERROR.getInfo());
        }

        return RefundMarketPayOrderResponseDTO.builder()
                .userId(behavior.getUserId())
                .orderId(behavior.getOrderId())
                .teamId(behavior.getTeamId())
                .code(behavior.getTradeRefundBehaviorEnum().getCode())
                .info(behavior.getTradeRefundBehaviorEnum().getInfo())
                .build();
    }

    @Override
    public void restoreTeamLockStock(TeamRefundSuccess teamRefundSuccess) throws Exception {
        if (null == teamRefundSuccess) {
            return;
        }
        // 退单类型 → 退单策略：不同类型的逆向动作不同（已成团的团已收口，不还名额）
        RefundTypeEnumVO refundType;
        try {
            refundType = RefundTypeEnumVO.getRefundTypeEnumVOByCode(teamRefundSuccess.getType());
        } catch (IllegalArgumentException e) {
            // 类型不认识是数据问题，重试多少次都不会变，记日志跳过即可
            log.warn("拼团退单-未知退单类型，跳过恢复锁单量 type:{} orderId:{}",
                    teamRefundSuccess.getType(), teamRefundSuccess.getOrderId());
            return;
        }
        IRefundOrderStrategy strategy = refundOrderStrategyMap.get(refundType.getStrategy());
        if (null == strategy) {
            log.error("拼团退单-未找到退单策略 strategy:{} type:{}", refundType.getStrategy(), refundType.getCode());
            throw new IllegalStateException("未找到退单策略:" + refundType.getStrategy());
        }
        strategy.reverseStock(teamRefundSuccess);
    }

    @Override
    public List<GroupBuyOrderDetailVO> queryTimeoutUnpaidOrderList() {
        return repository.queryTimeoutUnpaidOrderList();
    }

}
