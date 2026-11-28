package org.example.domain.trade.service.settlement.factory;

import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.domain.trade.service.settlement.filter.EndRuleFilter;
import org.example.domain.trade.service.settlement.filter.OutTradeNoRuleFilter;
import org.example.domain.trade.service.settlement.filter.SCRuleFilter;
import org.example.domain.trade.service.settlement.filter.SettableRuleFilter;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.LinkArmory;
import org.springframework.stereotype.Component;

/**
 * 交易结算规则过滤链工厂
 * <p>
 * 装配顺序：SC 渠道黑名单 → 外部交易单号 → 有效期可结算 → 结束节点。
 * </p>
 */
@Component
public class TradeSettlementRuleFilterFactory extends
        LinkArmory<TradeSettlementRuleCommandEntity, DynamicContext, TradeSettlementRuleFilterBackEntity> {

    public TradeSettlementRuleFilterFactory(SCRuleFilter scRuleFilter,
                                            OutTradeNoRuleFilter outTradeNoRuleFilter,
                                            SettableRuleFilter settableRuleFilter,
                                            EndRuleFilter endRuleFilter) {
        super("交易结算规则过滤链", scRuleFilter, outTradeNoRuleFilter, settableRuleFilter, endRuleFilter);
    }

}
