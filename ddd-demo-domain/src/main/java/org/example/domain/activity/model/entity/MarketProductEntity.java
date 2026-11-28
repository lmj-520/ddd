package org.example.domain.activity.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 营销商品实体
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MarketProductEntity {
    /**
     * 活动ID（可选）
     * 为空时走「渠道商品 → 关联表 → 活动ID」的换算路径；
     * 不为空时直接按活动ID查活动配置（交易域已知活动ID的场景）
     */
    private Long activityId;

    /**
     * 用户ID
     */
    private String userId;

    /**
     * 商品ID
     */
    private String goodsId;

    /**
     * 来源端：标记用户访问入口，如 H5 / APP / 小程序
     */
    private String source;

    /**
     * 推广渠道：引流渠道标识，如抖音广告、公众号活动、短信渠道码
     */
    private String channel;
}
