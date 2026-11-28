package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 人群标签明细表 PO；对应表 crowd_tags_detail；(tag_id, user_id) 唯一；判定时同步进 Redis
 */
@Data
@TableName("crowd_tags_detail")
public class CrowdTagsDetailPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 人群标签ID */
    private String tagId;

    /** 用户ID */
    private String userId;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
