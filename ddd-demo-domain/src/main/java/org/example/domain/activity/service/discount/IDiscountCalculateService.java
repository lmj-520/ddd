package org.example.domain.activity.service.discount;

import org.example.domain.activity.model.valobj.GroupBuyDiscount;

import java.math.BigDecimal;

/**
 * 折扣计算服务接口
 * 职责：根据活动折扣配置，计算商品优惠后的价格
 */
public interface IDiscountCalculateService {

    /**
     * 折扣计算
     *
     * @param userId           用户ID
     * @param originalPrice    商品原始价格
     * @param groupBuyDiscount 折扣计划配置
     * @return 商品优惠价格
     */
    BigDecimal calculate(String userId, BigDecimal originalPrice, GroupBuyDiscount groupBuyDiscount);

}
