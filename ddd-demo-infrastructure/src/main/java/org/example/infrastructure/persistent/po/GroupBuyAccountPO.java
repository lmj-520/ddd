package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 拼团账户表 PO；对应表 group_buy_account；用于限制参与次数 & 人群标签任务统计
 */
@Data
@TableName("group_buy_account")
public class GroupBuyAccountPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 用户ID */
    private String userId;

    /** 活动ID */
    private Long activityId;

    /** 拼单组队ID */
    private String teamId;

    /** 订单ID */
    private String orderId;

    /** 外部交易单号 */
    private String outTradeNo;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
