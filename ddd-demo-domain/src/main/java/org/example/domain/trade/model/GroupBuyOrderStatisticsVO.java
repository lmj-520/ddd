package org.example.domain.trade.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 拼团统计值对象（活动维度聚合）
 * 由 group_buy_order 表聚合而来，用于回答"这个活动已成团多少人"
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyOrderStatisticsVO {

    /** 活动ID */
    private Long activityId;

    /** 团总数 */
    private Integer teamCount;

    /** 已完成（成团）团数 */
    private Integer successTeamCount;

    /** 已完成（成团）人数 */
    private Integer completeUserCount;

    /** 锁定（占位）人数 */
    private Integer lockUserCount;

}
