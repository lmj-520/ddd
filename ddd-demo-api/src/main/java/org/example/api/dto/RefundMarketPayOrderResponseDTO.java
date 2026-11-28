package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 营销退单应答对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundMarketPayOrderResponseDTO {

    /** 用户ID */
    private String userId;

    /** 拼单明细订单ID */
    private String orderId;

    /** 拼单组队ID */
    private String teamId;

    /** 退单行为状态码：success / repeat / fail */
    private String code;

    /** 退单行为状态信息 */
    private String info;

}
