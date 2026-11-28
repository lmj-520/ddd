package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 回调任务表 PO；对应表 notify_task；成团后回调对接方，失败走任务补偿
 */
@Data
@TableName("notify_task")
public class NotifyTaskPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 活动ID */
    private Long activityId;

    /** 拼单组队ID */
    private String teamId;

    /** 回调种类 */
    private String notifyCategory;

    /** 回调类型（HTTP、MQ） */
    private String notifyType;

    /** 回调消息（MQ 目的地 topic:tag / 消息体）
     * 显式指定列名：驼峰自动转换会把 notifyMQ 拆成 notify_m_q，与实库列 notify_mq 不一致 */
    @TableField("notify_mq")
    private String notifyMQ;

    /** 回调接口地址 */
    private String notifyUrl;

    /** 回调次数 */
    private Integer notifyCount;

    /** 回调状态（0初始、1完成、2重试、3失败、4处理中） */
    private Integer notifyStatus;

    /** 乐观锁版本号（回调抢占时递增，用于数据库层裁决谁能发） */
    private Integer version;

    /** 回调参数（JSON） */
    private String parameterJson;

    /** 唯一标识 */
    private String uuid;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
