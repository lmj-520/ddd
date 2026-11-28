package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 退单命令实体
 * <p>
 * 退单入口的入参形状：用户 + 外部交易单号 + 渠道来源。
 * 规则链据此反查订单与团，再决定走哪种退单策略。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TradeRefundCommandEntity {

    /** 用户ID */
    private String userId;

    /** 外部交易单号 */
    private String outTradeNo;

    /** 渠道 */
    private String source;

    /** 来源 */
    private String channel;

}
