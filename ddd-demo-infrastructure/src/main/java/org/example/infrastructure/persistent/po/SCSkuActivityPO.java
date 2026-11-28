package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 渠道商品活动配置关联表 PO；对应表 sc_sku_activity
 * 活动定义（group_buy_activity）与渠道投放（sc_sku_activity）解耦后的关联关系表
 */
@Data
@TableName("sc_sku_activity")
public class SCSkuActivityPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;

    /** 渠道 */
    private String source;

    /** 来源 */
    private String channel;

    /** 活动ID（关联拼团活动表 activity_id） */
    private Long activityId;

    /** 商品ID */
    private String goodsId;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
