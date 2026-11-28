package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 用户拼单表 PO；对应表 group_buy_order（团维度，team_id 唯一）
 */
@Data
@TableName("group_buy_order")
public class GroupBuyOrderPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 拼单组队ID（首次发起拼团时生成） */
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

    /** 支付价格（原始价-优惠） */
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

    /** 回调类型（HTTP、MQ） */
    private String notifyType;

    /** 回调地址（成团后回调对接方） */
    private String notifyUrl;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
