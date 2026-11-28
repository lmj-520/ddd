package org.example.domain.trade.service.settlement.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 交易结算规则过滤链【节点2】外部交易单号过滤
 * <p>
 * 外部交易单号必须存在，且未处于退单状态，否则不做结算；
 * 查到的拼单明细写入链上下文，供后续节点（有效期校验）与链外落库使用。
 * </p>
 */
@Slf4j
@Component
public class OutTradeNoRuleFilter implements
        ILogicHandler<TradeSettlementRuleCommandEntity, DynamicContext, TradeSettlementRuleFilterBackEntity> {

    /** 链上共享键：拼单明细（人维度） */
    public static final String ORDER_DETAIL = "orderDetail";

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeSettlementRuleFilterBackEntity apply(TradeSettlementRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("结算规则过滤-外部单号校验 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        GroupBuyOrderDetailVO orderDetail = repository.queryOrderDetailByOutTradeNo(cmd.getUserId(), cmd.getOutTradeNo());
        if (null == orderDetail || TradeOrderStatusEnumVO.CLOSE.equals(TradeOrderStatusEnumVO.valueOf(orderDetail.getStatus()))) {
            log.error("结算规则过滤-不存在的外部交易单号或用户已退单 userId:{} outTradeNo:{}",
                    cmd.getUserId(), cmd.getOutTradeNo());
            throw new AppException(ResponseCode.E0104.getCode(), ResponseCode.E0104.getInfo());
        }

        // 拼单明细入上下文，交给下一个节点
        dynamicContext.setData(ORDER_DETAIL, orderDetail);
        return next(cmd, dynamicContext);
    }

}
