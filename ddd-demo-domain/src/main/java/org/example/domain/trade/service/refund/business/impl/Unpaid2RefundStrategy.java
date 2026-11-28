package org.example.domain.trade.service.refund.business.impl;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.aggregate.GroupBuyRefundAggregate;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.service.refund.business.AbstractRefundOrderStrategy;
import org.springframework.stereotype.Service;

/**
 * 未支付、未成团退单
 * <p>
 * 只退锁单量（完成量本来就没加过），明细置退单态，团状态不变（还在拼团中）。
 * </p>
 */
@Slf4j
@Service("unpaid2RefundStrategy")
public class Unpaid2RefundStrategy extends AbstractRefundOrderStrategy {

    @Override
    public void refundOrder(TradeRefundOrderEntity tradeRefundOrderEntity) {
        log.info("退单-未支付，未成团 userId:{} teamId:{} orderId:{}",
                tradeRefundOrderEntity.getUserId(), tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId());

        // 退单落库：明细置退单态，团锁单量-1
        NotifyTaskEntity notifyTaskEntity = repository.unpaid2Refund(
                GroupBuyRefundAggregate.buildUnpaid2RefundAggregate(tradeRefundOrderEntity, -1));

        // 同步退号：DB 锁单量已回退，Redis 占用的名额也要还回去，否则后续参团进不来
        doRestoreLockStock(tradeRefundOrderEntity, "未支付，未成团");

        // 发送退单消息，通知下游这单退了
        sendRefundNotifyMessage(notifyTaskEntity, "未支付，未成团");
    }

    @Override
    public void reverseStock(TeamRefundSuccess teamRefundSuccess) throws Exception {
        doReverseStock(teamRefundSuccess, "未支付，未成团，占用过名额要还回去");
    }

}
