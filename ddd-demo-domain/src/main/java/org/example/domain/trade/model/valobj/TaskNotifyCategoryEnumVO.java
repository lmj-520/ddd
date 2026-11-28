package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 回调任务种类枚举
 * <p>
 * 决定 notify_task 表的 notify_category 列取值，同时也是 uuid 幂等键的组成部分。
 * </p>
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
public enum TaskNotifyCategoryEnumVO {

    TRADE_SETTLEMENT("trade_settlement", "交易结算-成团回调"),

    TRADE_UNPAID2REFUND("trade_unpaid2refund", "交易退单-未支付&未成团"),
    TRADE_PAID2REFUND("trade_paid2refund", "交易退单-已支付&未成团"),
    TRADE_PAID_TEAM2REFUND("trade_paid_team2refund", "交易退单-已支付&已成团"),
    ;

    private String code;
    private String info;

    /**
     * 根据 code 值获取对应枚举
     */
    public static TaskNotifyCategoryEnumVO getByCode(String code) {
        for (TaskNotifyCategoryEnumVO enumVO : values()) {
            if (enumVO.getCode().equals(code)) {
                return enumVO;
            }
        }
        throw new RuntimeException("回调任务种类枚举值不存在: " + code);
    }

}
