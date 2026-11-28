package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 营销锁单应答对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LockMarketPayOrderResponseDTO {

    /** 拼单明细订单ID */
    private String orderId;

    /** 拼单组队ID */
    private String teamId;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 优惠金额 */
    private BigDecimal deductionPrice;

    /** 支付金额 */
    private BigDecimal payPrice;

    /** 交易订单状态：0初始、1完成、2失败、3退单 */
    private Integer tradeOrderStatus;

}
