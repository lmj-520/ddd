package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 拼单明细订单状态枚举
 * <p>
 * 取值与 group_buy_order_list.status 一致：0初始、1完成、2失败、3退单。
 * </p>
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
public enum TradeOrderStatusEnumVO {

    CREATE(0, "初始创建"),
    COMPLETE(1, "支付完成"),
    FAIL(2, "支付失败"),
    CLOSE(3, "用户退单"),
    ;

    private Integer code;
    private String info;

    /**
     * 对外序列化取状态值本身，避免把枚举对象结构暴露给调用方
     */
    public Integer getCode() {
        return code;
    }

    /**
     * 按状态值转换枚举
     *
     * @param code 状态值
     * @return 枚举，未知值统一返回 CREATE
     */
    public static TradeOrderStatusEnumVO valueOf(Integer code) {
        if (null == code) {
            return CREATE;
        }
        switch (code) {
            case 0:
                return CREATE;
            case 1:
                return COMPLETE;
            case 2:
                return FAIL;
            case 3:
                return CLOSE;
        }
        return CREATE;
    }

}
