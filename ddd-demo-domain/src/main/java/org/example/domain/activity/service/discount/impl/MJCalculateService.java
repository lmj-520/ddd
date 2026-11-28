package org.example.domain.activity.service.discount.impl;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.service.discount.AbstractDiscountCalculateService;
import org.example.types.common.Constants;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 满减优惠计算
 * marketExpr 格式：满减阈值,扣减金额，如 "100,10" 表示满100减10
 */
@Slf4j
@Service("MJ")
public class MJCalculateService extends AbstractDiscountCalculateService {

    @Override
    protected BigDecimal doCalculate(BigDecimal originalPrice, GroupBuyDiscount groupBuyDiscount) {
        log.info("满减优惠计算，折扣类型:{}", groupBuyDiscount.getDiscountType());

        // 1. 拆分表达式："100,10" → x=100（满减阈值）, y=10（扣减金额）
        String marketExpr = groupBuyDiscount.getMarketExpr();
        String[] split = marketExpr.split(Constants.SPLIT);
        BigDecimal x = new BigDecimal(split[0].trim());
        BigDecimal y = new BigDecimal(split[1].trim());

        // 2. 不满足最低满减约束，按原价返回
        if (originalPrice.compareTo(x) < 0) {
            return originalPrice;
        }

        // 3. 满减后价格
        BigDecimal deductionPrice = originalPrice.subtract(y);

        // 4. 最低支付1分钱
        if (deductionPrice.compareTo(BigDecimal.ZERO) <= 0) {
            return new BigDecimal("0.01");
        }

        return deductionPrice;
    }

}
