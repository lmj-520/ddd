package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 回调任务实体
 * <p>
 * 成团后写入本地消息表，由异步任务回调对接方，失败走重试补偿。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NotifyTaskEntity {

    /** 活动ID */
    private Long activityId;
    /** 拼单组队ID */
    private String teamId;
    /** 回调种类 */
    private String notifyCategory;
    /** 回调类型 */
    private String notifyType;
    /** 回调消息 */
    private String notifyMQ;
    /** 回调接口 */
    private String notifyUrl;
    /** 回调次数 */
    private Integer notifyCount;
    /** 回调状态（0初始、1完成、2重试、3失败、4处理中） */
    private Integer notifyStatus;
    /** 乐观锁版本号（回调抢占时递增，用于数据库层裁决谁能发） */
    private Integer version;
    /** 参数对象 */
    private String parameterJson;
    /** 唯一标识 */
    private String uuid;

    public String lockKey() {
        return "notify_job_lock_key_" + this.uuid;
    }

}
