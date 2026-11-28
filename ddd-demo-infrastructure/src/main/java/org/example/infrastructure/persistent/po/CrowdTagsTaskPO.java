package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 人群标签任务表 PO；对应表 crowd_tags_task；batch_id 唯一，用于跑批幂等/追溯
 */
@Data
@TableName("crowd_tags_task")
public class CrowdTagsTaskPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 人群标签ID */
    private String tagId;

    /** 批次ID（一次跑批的唯一标识） */
    private String batchId;

    /** 任务状态（0初始态、1执行完成、2执行失败） */
    private Integer taskStatus;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
