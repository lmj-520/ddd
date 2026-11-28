package org.example.domain.activity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 拼团活动折扣值对象
 * 活动配置 + 折扣配置的组合结果，一次查询整体返回给试算树使用
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyActivityDiscountVO {

    /** 活动ID */
    private Long activityId;

    /** 活动名称 */
    private String activityName;

    /** 来源 */
    private String source;

    /** 渠道 */
    private String channel;

    /** 商品ID */
    private String goodsId;

    /** 折扣配置 */
    private GroupBuyDiscount groupBuyDiscount;

    /** 拼团方式（0自动成团、1达成目标拼团） */
    private Integer groupType;

    /** 拼团次数限制 */
    private Integer takeLimitCount;

    /** 拼团目标 */
    private Integer target;

    /** 拼团时长（分钟） */
    private Integer validTime;

    /** 活动状态（0创建、1生效、2过期、3废弃） */
    private Integer status;

    /** 活动开始时间 */
    private Date startTime;

    /** 活动结束时间 */
    private Date endTime;

    /** 人群标签规则ID */
    private String tagId;

    /** 人群标签限定范围（0不限人群、1限定人群可参与） */
    private Integer tagScope;

    /**
     * 是否可见
     * <p>
     * 本项目不做「可见限制」维度：活动对所有用户可见，人群只用来限制「能不能参与」。
     * </p>
     */
    public boolean isVisible() {
        return true;
    }

    /**
     * 默认是否可参与（未考虑人群命中结果）
     * <p>
     * 语义：未命中人群时，是否还允许参与该活动。
     * 配置了人群限制（tag_scope=1）→ 默认不可参与；
     * 未配置或无限制 → 默认可参与。最终判定需与人群命中结果取或。
     * </p>
     */
    public boolean isEnable() {
        return !TagScopeEnum.get(tagScope).hasParticipateLimit(tagScope);
    }

    /**
     * 活动状态是否生效（status=1）
     * <p>
     * 与人群限制无关：活动创建（0）、过期（2）、废弃（3）均视为不可用。
     * </p>
     */
    public boolean isStatusEnable() {
        return status != null && status == 1;
    }

}
