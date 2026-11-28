package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 拼团退单消息
 * <p>
 * 退单成功后作为消息体发出：下游据此知道是谁、哪个团、哪一笔订单退了。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TeamRefundSuccess {

    /** 退单类型（RefundTypeEnumVO 的 code） */
    private String type;

    /** 用户ID */
    private String userId;

    /** 拼单组队ID */
    private String teamId;

    /** 活动ID */
    private Long activityId;

    /** 订单ID */
    private String orderId;

    /** 外部交易单号 */
    private String outTradeNo;

}
