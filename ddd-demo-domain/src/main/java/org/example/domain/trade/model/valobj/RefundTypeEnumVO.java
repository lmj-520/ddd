package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Arrays;

/**
 * 退单类型枚举
 * <p>
 * 退单分三类，由「团状态 × 订单状态」的组合唯一决定：
 * <ul>
 *     <li>未支付、未成团：只退锁单量，完成量不动</li>
 *     <li>已支付、未成团：锁单量与完成量一起退</li>
 *     <li>已支付、已成团：团已收口，不再恢复名额</li>
 * </ul>
 * 每个枚举值自带「匹配规则」与「对应策略的 Spring Bean 名」，
 * 新增场景时只改这一个枚举，规则链与策略注册都不用动。
 * </p>
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
public enum RefundTypeEnumVO {

    UNPAID_UNLOCK("unpaid_unlock", "unpaid2RefundStrategy", "未支付，未成团") {
        @Override
        public boolean matches(GroupBuyOrderEnumVO groupBuyOrderEnumVO, TradeOrderStatusEnumVO tradeOrderStatusEnumVO) {
            return GroupBuyOrderEnumVO.PROGRESS.equals(groupBuyOrderEnumVO)
                    && TradeOrderStatusEnumVO.CREATE.equals(tradeOrderStatusEnumVO);
        }
    },

    PAID_UNFORMED("paid_unformed", "paid2RefundStrategy", "已支付，未成团") {
        @Override
        public boolean matches(GroupBuyOrderEnumVO groupBuyOrderEnumVO, TradeOrderStatusEnumVO tradeOrderStatusEnumVO) {
            return GroupBuyOrderEnumVO.PROGRESS.equals(groupBuyOrderEnumVO)
                    && TradeOrderStatusEnumVO.COMPLETE.equals(tradeOrderStatusEnumVO);
        }
    },

    PAID_FORMED("paid_formed", "paidTeam2RefundStrategy", "已支付，已成团") {
        @Override
        public boolean matches(GroupBuyOrderEnumVO groupBuyOrderEnumVO, TradeOrderStatusEnumVO tradeOrderStatusEnumVO) {
            // 团已完成、或已完成含退单，都按「已成团」处理
            return (GroupBuyOrderEnumVO.COMPLETE.equals(groupBuyOrderEnumVO)
                    || GroupBuyOrderEnumVO.COMPLETE_FAIL.equals(groupBuyOrderEnumVO))
                    && TradeOrderStatusEnumVO.COMPLETE.equals(tradeOrderStatusEnumVO);
        }
    },
    ;

    private String code;
    /** 对应策略的 Spring Bean 名 */
    private String strategy;
    private String info;

    /**
     * 由各枚举值自行实现匹配逻辑
     */
    public abstract boolean matches(GroupBuyOrderEnumVO groupBuyOrderEnumVO, TradeOrderStatusEnumVO tradeOrderStatusEnumVO);

    /**
     * 按「团状态 × 订单状态」匹配退单类型
     *
     * @throws IllegalArgumentException 组合不支持退单
     */
    public static RefundTypeEnumVO getRefundStrategy(GroupBuyOrderEnumVO groupBuyOrderEnumVO,
                                                     TradeOrderStatusEnumVO tradeOrderStatusEnumVO) {
        return Arrays.stream(values())
                .filter(refundType -> refundType.matches(groupBuyOrderEnumVO, tradeOrderStatusEnumVO))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "不支持的退单状态组合: groupBuyOrderStatus=" + groupBuyOrderEnumVO
                                + ", tradeOrderStatus=" + tradeOrderStatusEnumVO));
    }

    /**
     * 按 code 取枚举
     */
    public static RefundTypeEnumVO getRefundTypeEnumVOByCode(String code) {
        for (RefundTypeEnumVO refundType : values()) {
            if (refundType.getCode().equals(code)) {
                return refundType;
            }
        }
        throw new IllegalArgumentException("退单类型枚举值不存在: " + code);
    }

}
