package org.example.domain.trade.service.refund.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;
import org.example.domain.trade.model.valobj.RefundTypeEnumVO;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;
import org.example.domain.trade.service.refund.business.IRefundOrderStrategy;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 退单规则过滤链【节点3·链尾】退单执行节点
 * <p>
 * 按「团状态 × 订单状态」匹配出退单类型，取对应策略执行真正的落库动作。
 * 策略以 Spring Bean 名注册在 Map 里，新增退单场景只需加一个策略 Bean，
 * 规则链本身不动。
 * </p>
 */
@Slf4j
@Component
public class RefundOrderNodeFilter implements
        ILogicHandler<TradeRefundCommandEntity, DynamicContext, TradeRefundBehaviorEntity> {

    /** 策略注册表：Bean 名 → 退单策略 */
    @Resource
    private Map<String, IRefundOrderStrategy> refundOrderStrategyMap;

    @Override
    public TradeRefundBehaviorEntity apply(TradeRefundCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("退单规则过滤-退单执行 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        GroupBuyOrderDetailVO orderDetail = dynamicContext.getData(DataNodeFilter.ORDER_DETAIL);
        GroupBuyTeamVO team = dynamicContext.getData(DataNodeFilter.TEAM);

        TradeOrderStatusEnumVO orderStatus = TradeOrderStatusEnumVO.valueOf(orderDetail.getStatus());
        GroupBuyOrderEnumVO teamStatus = GroupBuyOrderEnumVO.valueOf(team.getStatus());

        // 匹配退单类型，取对应策略
        RefundTypeEnumVO refundType = RefundTypeEnumVO.getRefundStrategy(teamStatus, orderStatus);
        IRefundOrderStrategy refundOrderStrategy = refundOrderStrategyMap.get(refundType.getStrategy());
        log.info("退单规则过滤-命中退单类型 type:{} strategy:{}", refundType.getCode(), refundType.getStrategy());

        // 执行退单
        refundOrderStrategy.refundOrder(TradeRefundOrderEntity.builder()
                .userId(cmd.getUserId())
                .orderId(orderDetail.getOrderId())
                .teamId(orderDetail.getTeamId())
                .activityId(team.getActivityId())
                .outTradeNo(cmd.getOutTradeNo())
                .build());

        return TradeRefundBehaviorEntity.builder()
                .userId(cmd.getUserId())
                .orderId(orderDetail.getOrderId())
                .teamId(orderDetail.getTeamId())
                .tradeRefundBehaviorEnum(TradeRefundBehaviorEntity.TradeRefundBehaviorEnum.SUCCESS)
                .build();
    }

}
