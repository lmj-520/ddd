package org.example.domain.activity.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 商品信息值对象
 * 由 infrastructure 从 sku 表查询后转换为领域对象，试算时提供商品原价
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SkuVO {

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

}
