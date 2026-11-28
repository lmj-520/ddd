package org.example.domain.trade.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 拼单明细值对象（人维度）
 * 对应 group_buy_order_list 表，由 Repository 从 PO 转换而来
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyOrderDetailVO {

    /** 用户ID */
    private String userId;

    /** 拼单组队ID */
    private String teamId;

    /** 订单ID（业务唯一） */
    private String orderId;

    /** 活动ID */
    private Long activityId;

    /** 拼团开始时间 */
    private Date startTime;

    /** 拼团结束时间 */
    private Date endTime;

    /** 商品ID */
    private String goodsId;

    /** 渠道 */
    private String source;

    /** 来源 */
    private String channel;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 优惠金额 */
    private BigDecimal deductionPrice;

    /** 支付价格 */
    private BigDecimal payPrice;

    /** 状态（0初始、1完成、2失败、3退单） */
    private Integer status;

    /** 外部交易单号（对接回调方） */
    private String outTradeNo;

    /** 外部交易时间 */
    private Date outTradeTime;

    /** 业务防重ID */
    private String bizId;

}
