package org.example.api.dto.admin;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 活动配置响应
 * <p>
 * 除展示用字段外，必须带上 {@code updateTime}：
 * 它同时是乐观锁版本令牌与前端"配置是否已被改动"的判断依据。
 * </p>
 */
@Data
public class ActivityConfigResponseDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 活动ID */
    private Long activityId;

    /** 活动名称 */
    private String activityName;

    /** 折扣配置ID */
    private String discountId;

    /** 活动开始时间 */
    private Date startTime;

    /** 活动结束时间 */
    private Date endTime;

    /** 成团人数 */
    private Integer target;

    /** 团有效期（分钟） */
    private Integer validTime;

    /** 单用户参与次数上限 */
    private Integer takeLimitCount;

    /** 活动状态：0-创建，1-生效，2-过期，3-废弃 */
    private Integer status;

    /** 人群标签ID */
    private String tagId;

    /** 人群范围标记位 */
    private Integer tagScope;

    /** 配置更新时间（乐观锁版本令牌） */
    private Date updateTime;

}
