package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;
import org.example.domain.trade.model.valobj.NotifyConfigVO;

import java.util.Date;

/**
 * 拼团组队实体对象（团维度）
 * <p>
 * 成团结算聚合的组成部分：描述"这个团现在是什么状态、还差几个人、要不要通知"。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyTeamEntity {

    /** 拼单组队ID */
    private String teamId;

    /** 活动ID */
    private Long activityId;

    /** 目标数量（成团所需人数） */
    private Integer targetCount;

    /** 完成数量（已支付完成人数） */
    private Integer completeCount;

    /** 锁单数量（已占位人数） */
    private Integer lockCount;

    /** 状态（0拼团中、1完成、2失败、3完成含退单） */
    private GroupBuyOrderEnumVO status;

    /** 拼团开始时间（参与拼团时间） */
    private Date validStartTime;

    /** 拼团结束时间（团有效时长截止） */
    private Date validEndTime;

    /** 回调配置 */
    private NotifyConfigVO notifyConfigVO;

}
