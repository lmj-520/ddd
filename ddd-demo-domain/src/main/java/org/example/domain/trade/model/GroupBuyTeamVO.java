package org.example.domain.trade.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 拼团团队值对象（团维度）
 * 对应 group_buy_order 表，由 Repository 从 PO 转换而来
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyTeamVO {

    /** 拼单组队ID */
    private String teamId;

    /** 活动ID */
    private Long activityId;

    /** 渠道 */
    private String source;

    /** 来源 */
    private String channel;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 优惠金额 */
    private BigDecimal deductionPrice;

    /** 支付价格 */
    private BigDecimal payPrice;

    /** 拼团目标人数 */
    private Integer targetCount;

    /** 已支付完成人数 */
    private Integer completeCount;

    /** 拼团锁定人数（占位） */
    private Integer lockCount;

    /** 拼团状态（0拼团中、1完成、2失败） */
    private Integer status;

    /** 拼团开始时间 */
    private Date startTime;

    /** 拼团结束时间 */
    private Date endTime;

    /** 拼团有效截止时间 */
    private Date validTime;

    /** 回调类型（HTTP、MQ），成团后用哪种方式通知对接方 */
    private String notifyType;

    /** 回调地址（成团后回调对接方） */
    private String notifyUrl;

    /** MQ 回调目的地（不落库：团表只存回调方式与地址，读团时由基础设施层按配置注入，格式 topic:tag） */
    private String notifyMQ;

}
