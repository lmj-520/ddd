package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 折扣配置表 PO；对应表 group_buy_discount
 */
@Data
@TableName("group_buy_discount")
public class GroupBuyDiscountPO {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 折扣ID */
    private String discountId;

    /** 折扣标题 */
    private String discountName;

    /** 折扣描述 */
    private String discountDesc;

    /** 折扣类型（0:base 基础折扣、1:tag 人群折扣） */
    private Integer discountType;

    /** 优惠计划（ZJ:直减、ZK:折扣、N:N元购） */
    private String marketPlan;

    /** 优惠表达式（如：10 表示直减10元 / 0.9 表示9折） */
    private String marketExpr;

    /** 人群标签ID（discount_type=1 时生效，命中人群额外优惠） */
    private String tagId;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
