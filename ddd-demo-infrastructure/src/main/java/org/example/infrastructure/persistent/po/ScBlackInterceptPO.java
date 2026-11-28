package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 渠道黑名单 PO；对应表 sc_black_intercept；签约渠道下架后不记账
 */
@Data
@TableName("sc_black_intercept")
public class ScBlackInterceptPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 来源 */
    private String source;

    /** 渠道 */
    private String channel;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
