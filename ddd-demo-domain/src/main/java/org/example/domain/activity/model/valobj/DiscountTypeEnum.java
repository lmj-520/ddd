package org.example.domain.activity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 折扣类型枚举
 * 对应 group_buy_discount 表 discount_type 字段：
 * 0-基础优惠（所有人群可见）、1-人群标签优惠（命中标签才可参与）
 */
@Getter
@AllArgsConstructor
public enum DiscountTypeEnum {

    BASE(0, "基础优惠"),
    TAG(1, "人群标签优惠"),
    ;

    private final Integer code;
    private final String info;

    public static DiscountTypeEnum get(Integer code) {
        for (DiscountTypeEnum type : values()) {
            if (type.getCode().equals(code)) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的折扣类型: " + code);
    }

}
