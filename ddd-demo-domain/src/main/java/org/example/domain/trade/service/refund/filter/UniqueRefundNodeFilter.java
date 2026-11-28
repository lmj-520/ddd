package org.example.domain.trade.service.refund.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.springframework.stereotype.Component;

/**
 * 退单规则过滤链【节点2】重复退单校验节点
 * <p>
 * 明细已是退单态（status=3）说明这单已经退过了，直接返回「重复退单」终止链，
 * 不再重复回退团计数——这是退单幂等的关键节点。
 * </p>
 */
@Slf4j
@Component
public class UniqueRefundNodeFilter implements
        ILogicHandler<TradeRefundCommandEntity, DynamicContext, TradeRefundBehaviorEntity> {

    @Override
    public TradeRefundBehaviorEntity apply(TradeRefundCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("退单规则过滤-重复退单校验 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        GroupBuyOrderDetailVO orderDetail = dynamicContext.getData(DataNodeFilter.ORDER_DETAIL);
        if (TradeOrderStatusEnumVO.CLOSE.equals(TradeOrderStatusEnumVO.valueOf(orderDetail.getStatus()))) {
            log.info("退单规则过滤-重复退单，直接幂等返回 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());
            return TradeRefundBehaviorEntity.builder()
                    .userId(orderDetail.getUserId())
                    .orderId(orderDetail.getOrderId())
                    .teamId(orderDetail.getTeamId())
                    .tradeRefundBehaviorEnum(TradeRefundBehaviorEntity.TradeRefundBehaviorEnum.REPEAT)
                    .build();
        }

        return next(cmd, dynamicContext);
    }

}
