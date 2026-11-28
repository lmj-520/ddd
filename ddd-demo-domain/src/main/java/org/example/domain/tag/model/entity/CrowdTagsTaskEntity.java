package org.example.domain.tag.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 人群标签跑批任务对象
 * 对应表：crowd_tags_task
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CrowdTagsTaskEntity {

    /** 自增主键 */
    private Long id;
    /** 人群标签ID */
    private String tagId;
    /** 批次ID，一次跑批的唯一标识 */
    private String batchId;
    /** 任务状态：0初始态、1执行完成、2执行失败 */
    private Integer taskStatus;
    /** 创建时间 */
    private Date createTime;
    /** 更新时间 */
    private Date updateTime;

}
