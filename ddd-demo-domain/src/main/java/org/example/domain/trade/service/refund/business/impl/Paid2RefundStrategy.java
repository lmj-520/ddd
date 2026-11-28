package org.example.domain.trade.service.refund.business.impl;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.aggregate.GroupBuyRefundAggregate;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.service.refund.business.AbstractRefundOrderStrategy;
import org.springframework.stereotype.Service;

/**
 * 已支付、未成团退单
 * <p>
 * 锁单量与完成量一起退（-1、-1），明细置退单态，团状态不变（还在拼团中）。
 * </p>
 */
@Slf4j
@Service("paid2RefundStrategy")
public class Paid2RefundStrategy extends AbstractRefundOrderStrategy {

    @Override
    public void refundOrder(TradeRefundOrderEntity tradeRefundOrderEntity) {
        log.info("退单-已支付，未成团 userId:{} teamId:{} orderId:{}",
                tradeRefundOrderEntity.getUserId(), tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId());

        // 退单落库：明细置退单态，团锁单量-1、完成量-1
        NotifyTaskEntity notifyTaskEntity = repository.paid2Refund(
                GroupBuyRefundAggregate.buildPaid2RefundAggregate(tradeRefundOrderEntity, -1, -1));

        // 同步退号：DB 锁单量已回退，Redis 占用的名额也要还回去，否则后续参团进不来
        doRestoreLockStock(tradeRefundOrderEntity, "已支付，未成团");

        // 发送退单消息，通知下游这单退了
        sendRefundNotifyMessage(notifyTaskEntity, "已支付，未成团");
    }

    @Override
    public void reverseStock(TeamRefundSuccess teamRefundSuccess) throws Exception {
        doReverseStock(teamRefundSuccess, "已支付，未成团，占用过名额要还回去");
    }

}
