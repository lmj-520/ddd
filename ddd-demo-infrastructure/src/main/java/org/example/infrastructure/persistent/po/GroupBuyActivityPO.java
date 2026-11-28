package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 拼团活动表 PO；对应表 group_buy_activity
 */
@Data
@TableName("group_buy_activity")
public class GroupBuyActivityPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 活动ID（业务唯一标识） */
    private Long activityId;

    /** 活动名称 */
    private String activityName;

    /** 折扣ID（关联折扣配置表） */
    private String discountId;

    /** 拼团方式（0自动成团、1达成目标拼团） */
    private Integer groupType;

    /** 个人拼团次数限制 */
    private Integer takeLimitCount;

    /** 拼团目标人数（成团人数） */
    private Integer target;

    /** 拼团有效时长（单位：分钟） */
    private Integer validTime;

    /** 活动状态（0创建、1生效、2过期、3废弃） */
    private Integer status;

    /** 活动开始时间 */
    private Date startTime;

    /** 活动结束时间 */
    private Date endTime;

    /** 人群标签规则ID（关联人群标签表） */
    private String tagId;

    /** 人群标签限定范围（0不限人群、1限定人群可参与） */
    private Integer tagScope;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
