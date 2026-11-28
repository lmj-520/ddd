package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 拼团交易结算规则反馈
 * <p>
 * 链尾节点返回：本次结算所属团的关键信息（人数、状态、有效期）。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TradeSettlementRuleFilterBackEntity {
    /** 拼单组队ID */
    private String teamId;
    /** 活动ID */
    private Long activityId;
    /** 拼团目标人数 */
    private Integer targetCount;
    /** 已完成人数 */
    private Integer completeCount;
    /** 已锁定人数 */
    private Integer lockCount;
    /** 团状态（0拼单中、1完成、2失败） */
    private Integer status;
    /** 拼团开始时间 */
    private Date startTime;
    /** 拼团有效期截止时间 */
    private Date endTime;
    /** 回调地址（成团后回调对接方） */
    private String notifyUrl;
    /** 回调类型（HTTP、MQ）：成团后用哪种方式通知对接方 */
    private String notifyType;
    /** MQ 回调目的地（回调类型为 MQ 时有值，格式 topic:tag） */
    private String notifyMQ;
}
