package org.example.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 商品营销请求对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoodsMarketRequestDTO {

    /** 用户ID */
    private String userId;

    /** 商品ID */
    private String goodsId;

    /** 来源端：H5 / APP / 小程序 */
    private String source;

    /** 推广渠道 */
    private String channel;

    /** 活动ID，为空时由渠道商品关联表换算 */
    private Long activityId;

}
