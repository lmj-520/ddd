package org.example.domain.trade.service.refund.factory;

import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.service.refund.filter.DataNodeFilter;
import org.example.domain.trade.service.refund.filter.RefundOrderNodeFilter;
import org.example.domain.trade.service.refund.filter.UniqueRefundNodeFilter;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.LinkArmory;
import org.springframework.stereotype.Component;

/**
 * 退单规则过滤链工厂
 * <p>
 * 装配顺序：数据加载 → 重复退单校验 → 退单执行。
 * </p>
 */
@Component
public class TradeRefundRuleFilterFactory extends
        LinkArmory<TradeRefundCommandEntity, DynamicContext, TradeRefundBehaviorEntity> {

    public TradeRefundRuleFilterFactory(DataNodeFilter dataNodeFilter,
                                        UniqueRefundNodeFilter uniqueRefundNodeFilter,
                                        RefundOrderNodeFilter refundOrderNodeFilter) {
        super("退单规则过滤链", dataNodeFilter, uniqueRefundNodeFilter, refundOrderNodeFilter);
    }

}
