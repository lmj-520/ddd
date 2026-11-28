package org.example.domain.trade.service.lock.factory;

import org.example.domain.trade.model.entity.TradeLockRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeLockRuleFilterBackEntity;
import org.example.domain.trade.service.lock.filter.ActivityUsabilityRuleFilter;
import org.example.domain.trade.service.lock.filter.TeamStockOccupyRuleFilter;
import org.example.domain.trade.service.lock.filter.UserTakeLimitRuleFilter;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.LinkArmory;
import org.springframework.stereotype.Component;

/**
 * 交易规则过滤链：装配工厂
 * <p>
 * 装配顺序 = 校验顺序：活动可用性 → 用户限次 → 库存占位。
 * 构造器注入三个无状态 filter（同一实例可进多条链），
 * Spring 启动时装配一次，之后整条链固定。
 * </p>
 */
@Component
public class TradeLockRuleFilterFactory extends
        LinkArmory<TradeLockRuleCommandEntity, DynamicContext, TradeLockRuleFilterBackEntity> {

    public TradeLockRuleFilterFactory(ActivityUsabilityRuleFilter activityUsabilityRuleFilter,
                                      UserTakeLimitRuleFilter userTakeLimitRuleFilter,
                                      TeamStockOccupyRuleFilter teamStockOccupyRuleFilter) {
        super("交易规则过滤链", activityUsabilityRuleFilter, userTakeLimitRuleFilter, teamStockOccupyRuleFilter);
    }
}
