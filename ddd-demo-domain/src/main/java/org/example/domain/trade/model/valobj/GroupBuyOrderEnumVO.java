package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 拼团团状态枚举（团维度）
 * <p>
 * 取值与 group_buy_order.status 一致：0拼团中、1完成、2失败、3完成含退单。
 * </p>
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
public enum GroupBuyOrderEnumVO {

    PROGRESS(0, "拼团中"),
    COMPLETE(1, "完成"),
    FAIL(2, "失败"),
    COMPLETE_FAIL(3, "完成-含退单"),
    ;

    private Integer code;
    private String info;

    /**
     * 按状态值转换枚举
     *
     * @param code 状态值
     * @return 枚举；未匹配时抛异常（团状态不存在属于脏数据，不能静默降级）
     */
    public static GroupBuyOrderEnumVO valueOf(Integer code) {
        if (null == code) {
            throw new IllegalArgumentException("团状态不能为空");
        }
        switch (code) {
            case 0:
                return PROGRESS;
            case 1:
                return COMPLETE;
            case 2:
                return FAIL;
            case 3:
                return COMPLETE_FAIL;
        }
        throw new IllegalArgumentException("未知的团状态 code=" + code);
    }

}
