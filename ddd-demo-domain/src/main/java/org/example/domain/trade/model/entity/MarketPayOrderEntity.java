package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;

import java.math.BigDecimal;

/**
 * 拼单营销订单实体
 * <p>
 * 锁单 / 查询未支付订单时返回给调用方的订单视图。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MarketPayOrderEntity {

    /** 拼单组队ID */
    private String teamId;

    /** 拼单明细订单ID */
    private String orderId;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 优惠金额 */
    private BigDecimal deductionPrice;

    /** 支付金额 */
    private BigDecimal payPrice;

    /** 拼单明细状态 */
    private TradeOrderStatusEnumVO tradeOrderStatusEnumVO;

}
