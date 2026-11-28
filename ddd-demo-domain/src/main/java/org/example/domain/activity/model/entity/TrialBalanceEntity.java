package org.example.domain.activity.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 营销商品实体
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TrialBalanceEntity {
    /**
     * 商品ID
     */
    private String goodsId;

    /**
     * 商品名称
     */
    private String goodsName;

    /**
     * 原价
     */
    private BigDecimal originalPrice;

    /**
     * 商品图片URL
     */
    private String imageUrl;

    /**
     * 来源（sku 表同步过来的渠道来源标识）
     */
    private String source;

    /**
     * 渠道（sku 表同步过来的推广渠道标识）
     */
    private String channel;

    /**
     * 抵扣价格/优惠价格
     */
    private BigDecimal deductionPrice;

    /**
     * 支付金额（优惠后价格）
     */
    private BigDecimal payPrice;

    /**
     * 目标数量（活动限购数量，达到该数量活动结束）
     */
    private Integer targetCount;

    /**
     * 活动开始时间
     */
    private Date startTime;

    /**
     * 活动结束时间
     */
    private Date endTime;

    /**
     * 是否可见：true-前台展示，false-前台隐藏
     */
    private Boolean isVisible;

    /**
     * 是否启用：true-启用活动，false-停用活动
     */
    private Boolean isEnable;

    /**
     * 活动配置信息
     * 交易域由此拿到 activityId、活动名称、成团目标等配置
     */
    private GroupBuyActivityDiscountVO groupBuyActivityDiscountVO;

}
