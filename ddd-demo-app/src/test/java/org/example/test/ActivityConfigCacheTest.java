package org.example.test;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.service.IIndexGroupBuyMarketService;
import org.example.infrastructure.cache.ActivityConfigCache;
import org.example.infrastructure.persistent.dao.IGroupBuyActivityDao;
import org.example.infrastructure.persistent.po.GroupBuyActivityPO;
import org.example.infrastructure.redis.IRedisService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 活动配置两级缓存测试（L1 本地缓存 → L2 Redis → DB 兜底）
 */
@Slf4j
@SpringBootTest
@DisplayName("活动配置两级缓存测试")
public class ActivityConfigCacheTest {

    private static final Long ACTIVITY_ID = 100123L;

    private static final String REDIS_KEY = "group_buy:activity:config:" + ACTIVITY_ID;

    @Resource
    private IActivityRepository activityRepository;

    @Resource
    private ActivityConfigCache activityConfigCache;

    @Resource
    private IRedisService redisService;

    @Resource
    private IGroupBuyActivityDao groupBuyActivityDao;

    @Resource
    private IIndexGroupBuyMarketService indexGroupBuyMarketService;

    @BeforeEach
    public void cleanCache() {
        activityConfigCache.evict(ACTIVITY_ID);
    }

    @Test
    @DisplayName("缓存命中返回独立副本；失效后能读到新配置")
    public void test_cache_hit_and_evict() {
        // 1. 首次查询：走 DB 并回填 L1/L2
        GroupBuyActivityDiscountVO first = activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID);
        Assertions.assertNotNull(first, "活动配置应能查到");
        Assertions.assertEquals(ACTIVITY_ID, first.getActivityId(), "活动ID应一致");
        Assertions.assertTrue(redisService.isExists(REDIS_KEY), "L2 Redis 应已回填");

        // 2. 再次查询：命中缓存，返回的是独立副本（防止跨请求共享可变对象被改坏）
        GroupBuyActivityDiscountVO second = activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID);
        Assertions.assertNotNull(second, "活动配置应能查到");
        Assertions.assertNotSame(first, second, "缓存返回的应是独立副本");
        Assertions.assertEquals(first.getActivityName(), second.getActivityName(), "缓存内容应一致");
        Assertions.assertNotSame(first.getGroupBuyDiscount(), second.getGroupBuyDiscount(), "折扣子对象也应独立");

        String originName = first.getActivityName();
        // 3. 改配置，不失效缓存 → 仍读到旧值
        groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                .set(GroupBuyActivityPO::getActivityName, "缓存测试活动"));
        try {
            GroupBuyActivityDiscountVO stale = activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID);
            Assertions.assertNotEquals("缓存测试活动", stale.getActivityName(), "未失效时仍是旧配置");

            // 4. 失效缓存 → 立即读到新值
            activityConfigCache.evict(ACTIVITY_ID);
            Assertions.assertFalse(redisService.isExists(REDIS_KEY), "失效后 L2 应被清掉");
            GroupBuyActivityDiscountVO fresh = activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID);
            Assertions.assertEquals("缓存测试活动", fresh.getActivityName(), "失效后应读到新配置");
        } finally {
            groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                    .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                    .set(GroupBuyActivityPO::getActivityName, originName));
            activityConfigCache.evict(ACTIVITY_ID);
        }
    }

    @Test
    @DisplayName("活动不存在时返回 null，且不写缓存")
    public void test_cache_miss_not_exist() {
        GroupBuyActivityDiscountVO vo = activityRepository.queryGroupBuyActivityDiscountVO(999999L);
        Assertions.assertNull(vo, "活动不存在应返回 null");
        Assertions.assertFalse(redisService.isExists("group_buy:activity:config:999999"), "查不到不应写缓存");
    }

    @Test
    @DisplayName("业务链路（营销试算）确实经过缓存")
    public void test_business_path_goes_through_cache() throws Exception {
        activityConfigCache.evict(ACTIVITY_ID);
        Assertions.assertFalse(redisService.isExists(REDIS_KEY), "用例开始时缓存应为空");

        // 走完整试算责任树（Service → 工厂 → SwitchRoot → MarketNode → EndNode）
        TrialBalanceEntity trialBalanceEntity = indexGroupBuyMarketService.indexMarketTrial(
                MarketProductEntity.builder()
                        .activityId(ACTIVITY_ID)
                        .userId("user001")
                        .goodsId("9890001")
                        .source("s01")
                        .channel("c01")
                        .build());

        Assertions.assertNotNull(trialBalanceEntity, "试算应成功");
        Assertions.assertTrue(redisService.isExists(REDIS_KEY), "试算链路应已把活动配置写入缓存");
        Assertions.assertNotNull(trialBalanceEntity.getGroupBuyActivityDiscountVO(), "试算结果应携带活动配置");
        Assertions.assertEquals(ACTIVITY_ID, trialBalanceEntity.getGroupBuyActivityDiscountVO().getActivityId(),
                "试算取到的活动配置应正确");
    }

}
