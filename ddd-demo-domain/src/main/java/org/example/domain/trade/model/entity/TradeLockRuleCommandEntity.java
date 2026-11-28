package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.activity.model.entity.TrialBalanceEntity;

import java.math.BigDecimal;

/**
 * 交易规则过滤链：入参命令
 * <p>
 *
 * {@code isEnable} 标志位，而不是像源码那样在过滤器里再查一次人群位图。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TradeLockRuleCommandEntity {

    /** 用户ID */
    private String userId;
    /** 团ID（为空表示新团） */
    private String teamId;
    /** 活动ID */
    private Long activityId;
    /** 商品ID */
    private String goodsId;
    /** 来源 */
    private String source;
    /** 渠道 */
    private String channel;
    /** 原始价格 */
    private BigDecimal originalPrice;
    /** 优惠价格 */
    private BigDecimal deductionPrice;
    /** 支付价格 */
    private BigDecimal payPrice;
    /** 外部交易单号 */
    private String outTradeNo;
    /** 优惠试算结果（人群命中标志复用） */
    private TrialBalanceEntity trialBalance;
    /** 回调类型（HTTP、MQ）：成团后用哪种方式通知对接方 */
    private String notifyType;
    /** 回调地址：开新团时落库到团记录 */
    private String notifyUrl;

}
