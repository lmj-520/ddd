package org.example.domain.activity.service.discount.impl;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.service.discount.AbstractDiscountCalculateService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 直减优惠计算
 * marketExpr 格式：扣减金额，如 "20" 表示直减20元
 */
@Slf4j
@Service("ZJ")
public class ZJCalculateService extends AbstractDiscountCalculateService {

    @Override
    protected BigDecimal doCalculate(BigDecimal originalPrice, GroupBuyDiscount groupBuyDiscount) {
        log.info("直减优惠计算，折扣类型:{}", groupBuyDiscount.getDiscountType());

        // 1. 折扣表达式 - 直减为扣减金额
        String marketExpr = groupBuyDiscount.getMarketExpr();

        // 2. 折扣价格 = 原价 - 扣减金额
        BigDecimal deductionPrice = originalPrice.subtract(new BigDecimal(marketExpr));

        // 3. 判断折扣后金额，最低支付1分钱
        if (deductionPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return new BigDecimal("0.01");
        }

        return deductionPrice;
    }

}
