package org.example.domain.trade.service.refund.business;

import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;

/**
 * 退单策略接口
 * <p>
 * 三种退单场景：
 * <ul>
 *     <li>未支付、未成团</li>
 *     <li>已支付、未成团</li>
 *     <li>已支付、已成团</li>
 * </ul>
 * </p>
 */
public interface IRefundOrderStrategy {

    /**
     * 执行退单落库
     */
    void refundOrder(TradeRefundOrderEntity tradeRefundOrderEntity) throws Exception;

    /**
     * 恢复锁单量
     * <p>
     * 已成团场景不需要恢复（团已收口），其余场景要还回占用的名额。
     * </p>
     */
    void reverseStock(TeamRefundSuccess teamRefundSuccess) throws Exception;

}
