package org.example.api.dto.admin;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 活动配置更新请求
 * <p>
 * 全量更新语义（PUT）：未传的字段视为不变。
 * </p>
 * <p>
 * {@code updateTime} 是乐观锁版本令牌：客户端先查配置拿到 updateTime，提交时带回；
 * 服务端把它放进 UPDATE 的 WHERE 条件，影响 0 行即说明配置已被他人修改，
 * 直接返回冲突让用户刷新重试，避免后提交者静默覆盖先提交者。
 * </p>
 */
@Data
public class ActivityConfigUpdateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 活动ID */
    private Long activityId;

    /** 活动名称 */
    private String activityName;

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

    /** 乐观锁版本令牌：客户端读到的配置更新时间 */
    private Date updateTime;

}
