package org.example.domain.activity.service.discount;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.DiscountTypeEnum;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.repository.IActivityRepository;

import jakarta.annotation.Resource;
import java.math.BigDecimal;

/**
 * 折扣计算服务抽象类（模板方法模式）
 */
@Slf4j
public abstract class AbstractDiscountCalculateService implements IDiscountCalculateService {

    @Resource
    protected IActivityRepository repository;

    @Override
    public BigDecimal calculate(String userId, BigDecimal originalPrice, GroupBuyDiscount groupBuyDiscount) {
        if (DiscountTypeEnum.TAG.getCode().equals(groupBuyDiscount.getDiscountType())) {
            boolean isCrowdRange = filterTagId(userId, groupBuyDiscount.getTagId());
            if (!isCrowdRange)
                return originalPrice;
        }
        return doCalculate(originalPrice, groupBuyDiscount);
    }

    /**
     * 具体折扣计算，由子类（ZJ/MJ/ZK/N）实现
     */
    protected abstract BigDecimal doCalculate(BigDecimal originalPrice, GroupBuyDiscount groupBuyDiscount);

    private boolean filterTagId(String userId, String tagId) {
        // 人群优惠（discount_type=1）：未命中人群则不享受该优惠，返回原价
        // 注意：这与活动级人群过滤（能否参与）是两件事：
        // - 活动级（group_buy_activity.tag_id）：决定用户能不能参与这个活动
        // - 折扣级（group_buy_discount.tag_id）：决定用户能不能享受这个额外优惠
        // 两者 tagId 来源不同表、语义独立，不可互相替代
        boolean isCrowdRange = repository.isTagCrowdRange(tagId, userId);
        if (!isCrowdRange) {
            log.info("用户未命中折扣优惠人群，不享受该优惠。tagId:{}, userId:{}", tagId, userId);
        }
        return isCrowdRange;
    }

}
