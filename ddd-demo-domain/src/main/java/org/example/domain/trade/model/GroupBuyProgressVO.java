package org.example.domain.trade.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 拼团进度值对象
 * 记录一个团的目标人数 / 已锁单人数 / 已完成人数 / 有效截止时间
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyProgressVO {

    /** 拼团目标人数 */
    private Integer targetCount;

    /** 已支付完成人数 */
    private Integer completeCount;

    /** 拼团锁定人数（占位） */
    private Integer lockCount;

    /** 拼团有效截止时间：建团时刻 + 活动配置的拼团有效时长（分钟） */
    private Date validTime;

}
