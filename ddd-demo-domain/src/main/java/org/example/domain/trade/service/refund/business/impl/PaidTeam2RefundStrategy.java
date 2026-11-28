package org.example.domain.trade.service.refund.business.impl;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.aggregate.GroupBuyRefundAggregate;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.service.refund.business.AbstractRefundOrderStrategy;
import org.springframework.stereotype.Service;

/**
 * 已支付、已成团退单
 * <p>
 * 团已经收口，锁单量与完成量一起退（-1、-1）。
 * 团状态要看退单后还剩几个人：全退了则团置失败，否则团置「完成-含退单」。
 * </p>
 */
@Slf4j
@Service("paidTeam2RefundStrategy")
public class PaidTeam2RefundStrategy extends AbstractRefundOrderStrategy {

    @Override
    public void refundOrder(TradeRefundOrderEntity tradeRefundOrderEntity) {
        log.info("退单-已支付，已成团 userId:{} teamId:{} orderId:{}",
                tradeRefundOrderEntity.getUserId(), tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId());

        GroupBuyTeamVO team = repository.queryGroupBuyTeamByTeamId(tradeRefundOrderEntity.getTeamId());
        Integer completeCount = null != team ? team.getCompleteCount() : null;

        // 退完这单就是最后一个人 → 团失败；否则团为「完成-含退单」
        GroupBuyOrderEnumVO teamStatus = (null != completeCount && 1 == completeCount)
                ? GroupBuyOrderEnumVO.FAIL
                : GroupBuyOrderEnumVO.COMPLETE_FAIL;

        // 退单落库：明细置退单态，团锁单量-1、完成量-1、团状态更新
        NotifyTaskEntity notifyTaskEntity = repository.paidTeam2Refund(
                GroupBuyRefundAggregate.buildPaidTeam2RefundAggregate(tradeRefundOrderEntity, -1, -1, teamStatus));

        // 发送退单消息，通知下游这单退了
        sendRefundNotifyMessage(notifyTaskEntity, "已支付，已成团");
    }

    @Override
    public void reverseStock(TeamRefundSuccess teamRefundSuccess) throws Exception {
        // 团已收口，队伍结束，不需要恢复锁单量
        log.info("退单-已支付，已成团，团已收口不恢复锁单量 userId:{} activityId:{} teamId:{}",
                teamRefundSuccess.getUserId(), teamRefundSuccess.getActivityId(), teamRefundSuccess.getTeamId());
    }

}
