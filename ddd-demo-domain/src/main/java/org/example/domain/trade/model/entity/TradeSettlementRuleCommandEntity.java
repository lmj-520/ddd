package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 拼团交易结算规则命令
 * <p>
 * 交易系统支付成功回调的入参：谁的哪笔单、在什么时候支付成功了。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TradeSettlementRuleCommandEntity {

    /** 来源 */
    private String source;
    /** 渠道 */
    private String channel;
    /** 用户ID */
    private String userId;
    /** 外部交易单号 */
    private String outTradeNo;
    /** 外部交易时间（用户支付完成时间） */
    private Date outTradeTime;

}
