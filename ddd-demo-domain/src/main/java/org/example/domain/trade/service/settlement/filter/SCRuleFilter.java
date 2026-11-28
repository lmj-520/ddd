package org.example.domain.trade.service.settlement.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 交易结算规则过滤链【节点1】SC 渠道来源过滤
 * <p>
 * 签约渠道下架后不记账：命中 sc_black_intercept 黑名单直接拦截。
 * </p>
 */
@Slf4j
@Component
public class SCRuleFilter implements
        ILogicHandler<TradeSettlementRuleCommandEntity, DynamicContext, TradeSettlementRuleFilterBackEntity> {

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeSettlementRuleFilterBackEntity apply(TradeSettlementRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("结算规则过滤-渠道黑名单校验 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        // sc 渠道黑名单拦截
        boolean intercept = repository.isSCBlackIntercept(cmd.getSource(), cmd.getChannel());
        if (intercept) {
            log.error("结算规则过滤-{}{} 渠道黑名单拦截", cmd.getSource(), cmd.getChannel());
            throw new AppException(ResponseCode.E0105.getCode(), ResponseCode.E0105.getInfo());
        }

        return next(cmd, dynamicContext);
    }

}
