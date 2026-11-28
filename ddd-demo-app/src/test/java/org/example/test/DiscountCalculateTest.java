package org.example.test;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.service.discount.IDiscountCalculateService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 折扣计算策略测试（ZJ直减 / MJ满减 / ZK折扣 / N元购）
 * 校验 Map 按 marketPlan 路由到对应策略 + 各策略的边界处理
 */
@Slf4j
@SpringBootTest
public class DiscountCalculateTest {

    /** Spring 自动把容器里所有 IDiscountCalculateService 实现按 Bean 名塞进这个 Map */
    @Resource
    private Map<String, IDiscountCalculateService> discountCalculateServiceMap;

    /** 构造基础优惠类型的折扣配置 */
    private GroupBuyDiscount discount(String marketPlan, String marketExpr) {
        return GroupBuyDiscount.builder()
                .discountId("TEST" + marketPlan)
                .discountName("测试折扣")
                .discountType(0)  // 基础优惠，不走人群过滤
                .marketPlan(marketPlan)
                .marketExpr(marketExpr)
                .build();
    }

    /** BigDecimal 比较：忽略小数位差异（compareTo == 0） */
    private void assertPrice(String caseName, BigDecimal expected, BigDecimal actual) {
        log.info("{} → 期望:{}，实际:{}", caseName, expected, actual);
        org.junit.jupiter.api.Assertions.assertEquals(0, expected.compareTo(actual), caseName + " 断言失败");
    }

    @Test
    public void test_map_route_all_types() {
        log.info("策略Map内容：{}", discountCalculateServiceMap.keySet());
        org.junit.jupiter.api.Assertions.assertEquals(4, discountCalculateServiceMap.size(), "应注册4种折扣策略");
        org.junit.jupiter.api.Assertions.assertTrue(discountCalculateServiceMap.containsKey("ZJ"), "缺少ZJ策略");
        org.junit.jupiter.api.Assertions.assertTrue(discountCalculateServiceMap.containsKey("MJ"), "缺少MJ策略");
        org.junit.jupiter.api.Assertions.assertTrue(discountCalculateServiceMap.containsKey("ZK"), "缺少ZK策略");
        org.junit.jupiter.api.Assertions.assertTrue(discountCalculateServiceMap.containsKey("N"), "缺少N策略");
    }

    @Test
    public void test_zj_直减() {
        IDiscountCalculateService service = discountCalculateServiceMap.get("ZJ");

        // 原价100减10 → 90
        assertPrice("ZJ 原价100减10", new BigDecimal("90"), service.calculate("user001", new BigDecimal("100"), discount("ZJ", "10")));

        // 优惠额超过原价 → 最低支付1分钱
        assertPrice("ZJ 原价5减20", new BigDecimal("0.01"), service.calculate("user001", new BigDecimal("5"), discount("ZJ", "20")));
    }

    @Test
    public void test_mj_满减() {
        IDiscountCalculateService service = discountCalculateServiceMap.get("MJ");

        // 满100减10：原价100 → 90
        assertPrice("MJ 原价100满100减10", new BigDecimal("90"), service.calculate("user001", new BigDecimal("100"), discount("MJ", "100,10")));

        // 不满足满减门槛 → 原价返回
        assertPrice("MJ 原价80不满100", new BigDecimal("80"), service.calculate("user001", new BigDecimal("80"), discount("MJ", "100,10")));
    }

    @Test
    public void test_zk_折扣() {
        IDiscountCalculateService service = discountCalculateServiceMap.get("ZK");

        // 九折：100 × 0.9 = 90
        assertPrice("ZK 原价100打9折", new BigDecimal("90"), service.calculate("user001", new BigDecimal("100"), discount("ZK", "0.9")));

        // 五折：100 × 0.5 = 50
        assertPrice("ZK 原价100打5折", new BigDecimal("50"), service.calculate("user001", new BigDecimal("100"), discount("ZK", "0.5")));
    }

    @Test
    public void test_n_元购() {
        IDiscountCalculateService service = discountCalculateServiceMap.get("N");

        // N元购：直接返回表达式里的金额
        assertPrice("N元购1.99", new BigDecimal("1.99"), service.calculate("user001", new BigDecimal("100"), discount("N", "1.99")));
    }

}
