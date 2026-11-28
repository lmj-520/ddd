package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 营销退单请求对象
 * <p>
 * 只暴露「谁退哪一笔单」：用户 + 外部交易单号。
 * 团 ID、活动 ID、订单状态一律由服务端按外部交易单号反查，
 * 不允许外部传入，避免退错单。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundMarketPayOrderRequestDTO {

    /** 用户ID */
    private String userId;

    /** 外部交易单号，外部调用幂等键 */
    private String outTradeNo;

    /** 来源端：H5 / APP / 小程序 */
    private String source;

    /** 推广渠道 */
    private String channel;

}
