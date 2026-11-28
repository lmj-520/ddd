package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 人群标签表 PO；对应表 crowd_tags
 */
@Data
@TableName("crowd_tags")
public class CrowdTagsPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 人群标签ID */
    private String tagId;

    /** 人群标签名称 */
    private String tagName;

    /** 人群标签描述 */
    private String tagDesc;

    /** 人群标签统计数量 */
    private Integer statistics;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
