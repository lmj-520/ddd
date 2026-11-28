package org.example.domain.trade.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;

/**
 * 拼团退单聚合
 * <p>
 * 一次退单的完整快照：退的是谁的哪笔单、团要退多少人、团最终是什么状态。
 * 聚合是退单的一致性边界——订单与团的计数必须一起改，
 * 散着传参容易出现「团计数退了、订单没退」这种半退状态。
 * </p>
 * <p>
 * 注意：这里的 lockCount / completeCount 是<b>增量</b>（用负数表示要退掉多少人），
 * 不是团当前的绝对值。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyRefundAggregate {

    /** 退单实体 */
    private TradeRefundOrderEntity tradeRefundOrderEntity;

    /** 退单进度（计数为增量，负数表示回退） */
    private GroupBuyProgressVO groupBuyProgress;

    /** 退单后团的状态 */
    private GroupBuyOrderEnumVO groupBuyOrderEnumVO;

    /**
     * 未支付未成团：只退锁单量，完成量不动
     */
    public static GroupBuyRefundAggregate buildUnpaid2RefundAggregate(TradeRefundOrderEntity tradeRefundOrderEntity,
                                                                      Integer lockCount) {
        GroupBuyRefundAggregate aggregate = new GroupBuyRefundAggregate();
        aggregate.setTradeRefundOrderEntity(tradeRefundOrderEntity);
        aggregate.setGroupBuyProgress(GroupBuyProgressVO.builder()
                .lockCount(lockCount)
                .build());
        return aggregate;
    }

    /**
     * 已支付未成团：锁单量与完成量一起退
     */
    public static GroupBuyRefundAggregate buildPaid2RefundAggregate(TradeRefundOrderEntity tradeRefundOrderEntity,
                                                                    Integer lockCount,
                                                                    Integer completeCount) {
        GroupBuyRefundAggregate aggregate = new GroupBuyRefundAggregate();
        aggregate.setTradeRefundOrderEntity(tradeRefundOrderEntity);
        aggregate.setGroupBuyProgress(GroupBuyProgressVO.builder()
                .lockCount(lockCount)
                .completeCount(completeCount)
                .build());
        return aggregate;
    }

    /**
     * 已支付已成团：锁单量与完成量一起退，并带上团的新状态
     */
    public static GroupBuyRefundAggregate buildPaidTeam2RefundAggregate(TradeRefundOrderEntity tradeRefundOrderEntity,
                                                                        Integer lockCount,
                                                                        Integer completeCount,
                                                                        GroupBuyOrderEnumVO groupBuyOrderEnumVO) {
        GroupBuyRefundAggregate aggregate = new GroupBuyRefundAggregate();
        aggregate.setTradeRefundOrderEntity(tradeRefundOrderEntity);
        aggregate.setGroupBuyProgress(GroupBuyProgressVO.builder()
                .lockCount(lockCount)
                .completeCount(completeCount)
                .build());
        aggregate.setGroupBuyOrderEnumVO(groupBuyOrderEnumVO);
        return aggregate;
    }

}
