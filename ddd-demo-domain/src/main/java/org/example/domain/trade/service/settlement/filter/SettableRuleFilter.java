package org.example.domain.trade.service.settlement.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * 交易结算规则过滤链【节点3】可结算规则过滤
 * <p>
 * 用户支付完成时间必须落在团的有效期内（团有效期截止时间 = 开团时间 + 有效时长），
 * 否则不记账；查到的团维度对象写入链上下文，供链尾节点与链外落库使用。
 * </p>
 */
@Slf4j
@Component
public class SettableRuleFilter implements
        ILogicHandler<TradeSettlementRuleCommandEntity, DynamicContext, TradeSettlementRuleFilterBackEntity> {

    /** 链上共享键：团维度对象（GroupBuyTeamVO） */
    public static final String TEAM = "team";

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeSettlementRuleFilterBackEntity apply(TradeSettlementRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("结算规则过滤-有效时间校验 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        // 上下文取拼单明细 → 团维度对象
        GroupBuyOrderDetailVO orderDetail = dynamicContext.getData(OutTradeNoRuleFilter.ORDER_DETAIL);
        GroupBuyTeamVO team = repository.queryGroupBuyTeamByTeamId(orderDetail.getTeamId());
        if (null == team) {
            log.error("结算规则过滤-拼团记录不存在 teamId:{}", orderDetail.getTeamId());
            throw new AppException(ResponseCode.E0107.getCode(), ResponseCode.E0107.getInfo());
        }

        // 外部交易时间（用户支付完成时间）必须在团有效期内，否则不记账
        Date outTradeTime = cmd.getOutTradeTime();
        if (null == outTradeTime || !outTradeTime.before(team.getValidTime())) {
            log.error("结算规则过滤-订单交易时间不在拼团有效时间范围内 teamId:{} outTradeTime:{} validTime:{}",
                    team.getTeamId(), outTradeTime, team.getValidTime());
            throw new AppException(ResponseCode.E0106.getCode(), ResponseCode.E0106.getInfo());
        }

        // 团维度对象入上下文，交给下一个节点
        dynamicContext.setData(TEAM, team);
        return next(cmd, dynamicContext);
    }

}
