package org.example.domain.trade.service;

import org.example.domain.trade.model.entity.TradePaySettlementEntity;
import org.example.domain.trade.model.entity.TradePaySuccessEntity;

/**
 * 拼团交易结算服务接口
 * <p>
 * 交易系统支付成功后回调营销系统，营销侧据此把拼单明细置为完成、
 * 累加团内完成人数，并在满员时把团置为完成（后续走回调通知交易系统）。
 * </p>
 */
public interface ITradeSettlementOrderService {

    /**
     * 营销结算
     *
     * @param tradePaySuccessEntity 交易支付成功订单实体
     * @return 交易结算订单实体
     */
    TradePaySettlementEntity settlementMarketPayOrder(TradePaySuccessEntity tradePaySuccessEntity) throws Exception;

}
