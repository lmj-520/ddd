package org.example.infrastructure.persistent.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 商品信息
 * 对应表 sku：拼团平台不管理商品主数据，仅同步一份用于试算取原价；
 * 生产环境通常由商品中心同步或调用外部接口查询
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("sku")
public class SkuPO {

    /** 自增主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 来源 */
    private String source;

    /** 渠道 */
    private String channel;

    /** 商品ID */
    private String goodsId;

    /** 商品名称 */
    private String goodsName;

    /** 原始价格 */
    private BigDecimal originalPrice;

    /** 商品图片URL */
    private String imageUrl;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

}
