package org.example.test;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.service.IIndexGroupBuyMarketService;
import org.example.domain.tag.repository.ICrowdBitmapRepository;
import org.example.infrastructure.cache.ActivityConfigCache;
import org.example.infrastructure.persistent.dao.IGroupBuyActivityDao;
import org.example.infrastructure.persistent.po.GroupBuyActivityPO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

/**
 * 营销试算责任树链路测试：
 * Service → 工厂 → RootNode(校验) → SwitchRoot(闸门) → MarketNode(并行查数据+折扣计算) →
 * EndNode(组装结果)
 */
@Slf4j
@SpringBootTest
public class TrialTreeTest {

        @Resource
        private IIndexGroupBuyMarketService indexGroupBuyMarketService;

        @Resource
        private IGroupBuyActivityDao groupBuyActivityDao;

        @Resource
        private ICrowdBitmapRepository crowdBitmapRepository;

        @Resource
        private ActivityConfigCache activityConfigCache;

        /**
         * 活动配置有缓存，改完配置必须失效，否则用例读到的是旧配置
         */
        @BeforeEach
        public void evictActivityConfigCache() {
                activityConfigCache.evict(ACTIVITY_ID);
        }

        private static final Long ACTIVITY_ID = 100123L;
        private static final String CROWD_TAG_ID = "tag001";

        /**
         * 场景一：未传 activityId —— 走「渠道商品 → sc_sku_activity → 活动ID → 活动配置」两段式查询
         */
        @Test
        public void test_indexMarketTrial() throws Exception {
                MarketProductEntity marketProductEntity = MarketProductEntity.builder()
                                .userId("user001")
                                .goodsId("9890001")
                                .source("s01")
                                .channel("c01")
                                .build();

                TrialBalanceEntity trialBalanceEntity = indexGroupBuyMarketService
                                .indexMarketTrial(marketProductEntity);

                log.info("营销试算结果：{}", JSON.toJSONString(trialBalanceEntity));

                // 断言：链路跑通 + 各字段取自正确的数据源
                Assertions.assertNotNull(trialBalanceEntity, "试算结果不应为null");
                Assertions.assertEquals("9890001", trialBalanceEntity.getGoodsId(), "商品ID应取自sku表");
                Assertions.assertEquals(0, new BigDecimal("100.00").compareTo(trialBalanceEntity.getOriginalPrice()),
                                "原价应为100");
                Assertions.assertEquals(0, new BigDecimal("10.00").compareTo(trialBalanceEntity.getDeductionPrice()),
                                "优惠金额应为10");
                Assertions.assertEquals(0, new BigDecimal("90.00").compareTo(trialBalanceEntity.getPayPrice()),
                                "支付价应为90");
                Assertions.assertTrue(trialBalanceEntity.getIsEnable(), "活动应处于生效状态");
                Assertions.assertTrue(trialBalanceEntity.getIsVisible(), "活动应处于可见状态");
                Assertions.assertEquals(3, trialBalanceEntity.getTargetCount(), "成团人数应为3");
        }

        /**
         * 场景二：已知 activityId —— 直接按活动ID查活动配置，跳过关联表换算（交易域场景）
         */
        @Test
        public void test_indexMarketTrial_withActivityId() throws Exception {
                MarketProductEntity marketProductEntity = MarketProductEntity.builder()
                                .activityId(100123L)
                                .userId("user001")
                                .goodsId("9890001")
                                .source("s01")
                                .channel("c01")
                                .build();

                TrialBalanceEntity trialBalanceEntity = indexGroupBuyMarketService
                                .indexMarketTrial(marketProductEntity);

                log.info("营销试算结果（按活动ID）：{}", JSON.toJSONString(trialBalanceEntity));

                Assertions.assertNotNull(trialBalanceEntity, "试算结果不应为null");
                Assertions.assertEquals(0, new BigDecimal("90.00").compareTo(trialBalanceEntity.getPayPrice()),
                                "支付价应为90");
                // 试算结果需透出活动配置，交易域由此拿到 activityId
                Assertions.assertNotNull(trialBalanceEntity.getGroupBuyActivityDiscountVO(), "试算结果应携带活动配置");
                Assertions.assertEquals(100123L, trialBalanceEntity.getGroupBuyActivityDiscountVO().getActivityId(),
                                "活动ID应为100123");
        }

        /**
         * 场景三：活动配置了人群参与限制（tag_scope=1）—— 验证人群闸门分支
         * 命中人群 → 允许参与（isEnable=true）；未命中人群 → 不可参与（isEnable=false），
         * 但试算链路不终止，仍能拿到价格（能不能参与由交易域锁单时拦截）。
         */
        @Test
        public void test_indexMarketTrial_withCrowdLimit() throws Exception {
                // 把活动临时改成「限定人群可参与」，跑完再还原
                groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                                .set(GroupBuyActivityPO::getTagScope, 1)
                                .set(GroupBuyActivityPO::getTagId, CROWD_TAG_ID));
                activityConfigCache.evict(ACTIVITY_ID);
                try {
                        // 命中人群：位图里预先标记 user001
                        crowdBitmapRepository.markUser(CROWD_TAG_ID, "user001");

                        TrialBalanceEntity hit = indexGroupBuyMarketService.indexMarketTrial(
                                        MarketProductEntity.builder()
                                                        .activityId(ACTIVITY_ID)
                                                        .userId("user001")
                                                        .goodsId("9890001")
                                                        .source("s01")
                                                        .channel("c01")
                                                        .build());
                        log.info("命中人群的试算结果：{}", JSON.toJSONString(hit));
                        Assertions.assertNotNull(hit, "命中人群的用户也应拿到试算结果");
                        Assertions.assertTrue(hit.getIsEnable(), "命中人群的用户应允许参与");
                        Assertions.assertTrue(hit.getIsVisible(), "活动对所有用户可见");

                        // 未命中人群
                        TrialBalanceEntity miss = indexGroupBuyMarketService.indexMarketTrial(
                                        MarketProductEntity.builder()
                                                        .activityId(ACTIVITY_ID)
                                                        .userId("user_not_exist")
                                                        .goodsId("9890001")
                                                        .source("s01")
                                                        .channel("c01")
                                                        .build());
                        log.info("未命中人群的试算结果：{}", JSON.toJSONString(miss));
                        Assertions.assertNotNull(miss, "未命中人群的用户也应拿到试算结果（试算不终止）");
                        Assertions.assertFalse(miss.getIsEnable(), "未命中人群的用户不可参与");
                        Assertions.assertTrue(miss.getIsVisible(), "活动对所有用户可见");
                        Assertions.assertEquals(0, new BigDecimal("90.00").compareTo(miss.getPayPrice()),
                                        "未命中人群也要能算出价格");
                } finally {
                        // 还原活动配置
                        groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                                        .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                                        .set(GroupBuyActivityPO::getTagScope, 0)
                                        .set(GroupBuyActivityPO::getTagId, CROWD_TAG_ID));
                        activityConfigCache.evict(ACTIVITY_ID);
                        // 还原位图：与 crowd_tags_detail 明细保持一致（3 人）
                        crowdBitmapRepository.clearCrowd(CROWD_TAG_ID);
                        crowdBitmapRepository.markUsers(CROWD_TAG_ID, List.of("user001", "user002", "user003"));
                }
        }

}
