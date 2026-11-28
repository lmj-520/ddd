package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 商品营销应答对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoodsMarketResponseDTO {

    /** 活动ID */
    private Long activityId;

    /** 商品ID */
    private String goodsId;

    /** 商品名称 */
    private String goodsName;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 商品图片URL */
    private String imageUrl;

    /** 来源 */
    private String source;

    /** 渠道 */
    private String channel;

    /** 优惠金额 */
    private BigDecimal deductionPrice;

    /** 支付金额 */
    private BigDecimal payPrice;

    /** 目标数量（活动限购数量，达到该数量活动结束） */
    private Integer targetCount;

    /** 活动开始时间 */
    private Date startTime;

    /** 活动结束时间 */
    private Date endTime;

    /** 是否可见：true-前台展示，false-前台隐藏 */
    private Boolean isVisible;

    /** 是否启用：true-启用活动，false-停用活动 */
    private Boolean isEnable;

}
