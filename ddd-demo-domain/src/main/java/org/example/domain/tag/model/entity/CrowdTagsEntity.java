package org.example.domain.tag.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 人群标签对象（标签定义 / 目录）
 * 对应表：crowd_tags
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CrowdTagsEntity {

    /** 自增主键 */
    private Long id;
    /** 人群标签ID */
    private String tagId;
    /** 人群标签名称 */
    private String tagName;
    /** 人群标签描述 */
    private String tagDesc;
    /** 人群标签统计量（当前命中人数） */
    private Integer statistics;
    /** 创建时间 */
    private Date createTime;
    /** 更新时间 */
    private Date updateTime;

}
