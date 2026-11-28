package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 退单行为实体
 * <p>
 * 退单执行结果，对外只回「做了什么」，不回内部细节。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TradeRefundBehaviorEntity {

    /** 用户ID */
    private String userId;

    /** 订单ID */
    private String orderId;

    /** 拼单组队ID */
    private String teamId;

    /** 退单行为 */
    private TradeRefundBehaviorEnum tradeRefundBehaviorEnum;

    /**
     * 退单行为枚举
     */
    @Getter
    @AllArgsConstructor
    @NoArgsConstructor
    public enum TradeRefundBehaviorEnum {

        SUCCESS("success", "退单成功"),
        REPEAT("repeat", "重复退单"),
        FAIL("fail", "退单失败"),

        ;

        private String code;
        private String info;
    }

}
