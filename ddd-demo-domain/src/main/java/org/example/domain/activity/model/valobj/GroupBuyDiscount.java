package org.example.domain.activity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 折扣配置值对象
 * 对应 group_buy_discount 表，由 Repository 从 PO 转换而来
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyDiscount {

    /** 折扣ID */
    private String discountId;

    /** 折扣标题 */
    private String discountName;

    /** 折扣描述 */
    private String discountDesc;

    /** 折扣类型（0基础优惠、1人群标签优惠） */
    private Integer discountType;

    /** 优惠计划（ZJ直减、ZK折扣、N元购） */
    private String marketPlan;

    /** 优惠表达式（如：10 直减10元 / 0.9 打9折） */
    private String marketExpr;

    /** 人群标签ID（限定人群优惠时使用，基础优惠为 null） */
    private String tagId;

}
