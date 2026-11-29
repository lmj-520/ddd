package org.example.domain.activity.service.trial.node;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.thread.QueryGroupBuyActivityDiscountVOThreadTask;
import org.example.domain.activity.model.thread.QuerySkuVOFromDBThreadTask;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.service.trial.AbstractGroupBuyMarketSupport;
import org.example.domain.activity.service.trial.factory.DefaultActivityStrategyFactory;
import org.example.types.design.framework.tree.StrategyHandler;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 开关节点：校验活动状态（是否可见、是否启用），
 * 生效 → 路由到 MarketNode 计算折扣；未生效 → 提前终止返回空结果
 */
@Slf4j
@Service
public class SwitchRoot extends
        AbstractGroupBuyMarketSupport<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> {

    @Autowired
    private ThreadPoolExecutor threadPoolExecutor;

    @Resource
    private IActivityRepository repository;

    @Resource
    private MarketNode marketNode;

    @Override
    protected void mutiThread(MarketProductEntity marketProductEntity,
            DefaultActivityStrategyFactory.DynamicConfig dynamicContext) {
        // 并发准备：查活动+折扣配置（下面闸门判断的数据来源）
        QueryGroupBuyActivityDiscountVOThreadTask task = new QueryGroupBuyActivityDiscountVOThreadTask(
                marketProductEntity.getActivityId(),
                marketProductEntity.getSource(),
                marketProductEntity.getChannel(),
                marketProductEntity.getGoodsId(),
                repository);
        FutureTask<GroupBuyActivityDiscountVO> futureTask = new FutureTask<>(task);
        threadPoolExecutor.execute(futureTask);

        // 商品查询与活动查询互不依赖，一并提交并行跑；
        // 原先两段各自 FutureTask.get() 是串行等待，等于把两次查库延迟叠加
        FutureTask<SkuVO> skuFutureTask = new FutureTask<>(new QuerySkuVOFromDBThreadTask(
                marketProductEntity.getGoodsId(), repository));
        threadPoolExecutor.execute(skuFutureTask);
        dynamicContext.setSkuFutureTask(skuFutureTask);

        try {
            dynamicContext.setGroupBuyActivityDiscountVO(futureTask.get());
        } catch (InterruptedException | ExecutionException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("查询活动配置失败", e);
        }
    }

    @Override
    public TrialBalanceEntity doApply(MarketProductEntity requestParameter,
            DefaultActivityStrategyFactory.DynamicConfig dynamicContext) throws Exception {
        GroupBuyActivityDiscountVO groupBuyActivityDiscountVO = dynamicContext.getGroupBuyActivityDiscountVO();

        // 闸门一：活动状态校验 —— 活动不存在、未生效、已过期、已废弃，一律终止链路
        if (groupBuyActivityDiscountVO == null || !groupBuyActivityDiscountVO.isStatusEnable()) {
            log.info("活动不可参与，试算提前终止 activityName: {}",
                    groupBuyActivityDiscountVO == null ? "null" : groupBuyActivityDiscountVO.getActivityName());
            return null;
        }

        // 闸门二：人群参与限制 —— 不终止链路，只算出标志位往下传
        // 语义：试算负责算价格，能不能参与由交易域锁单时判断（回传 enable 标志）。
        // 判定规则（对齐参考源码 TagNode 的 enable || isWithin）：
        // - 活动未配人群限制（tag_scope=0）→ 默认可参与
        // - 活动配了人群限制（tag_scope=1）→ 默认不可参与，但命中该人群标签的用户放行
        boolean enable = groupBuyActivityDiscountVO.isEnable();
        if (!enable) {
            String tagId = groupBuyActivityDiscountVO.getTagId();
            if (StringUtils.isBlank(tagId)) {
                // 活动配了人群限制却没配人群标签，属于配置缺失，保守处理：不可参与
                log.error("活动配置了人群参与限制但未配置人群标签，用户不可参与 activityName: {}",
                        groupBuyActivityDiscountVO.getActivityName());
            } else {
                boolean isWithin = repository.isTagCrowdRange(tagId, requestParameter.getUserId());
                enable = enable || isWithin;
                if (isWithin) {
                    log.info("用户命中活动人群标签，允许参与 activityName: {}, tagId: {}, userId: {}",
                            groupBuyActivityDiscountVO.getActivityName(), tagId, requestParameter.getUserId());
                } else {
                    log.info("用户未命中活动人群标签，不可参与 activityName: {}, tagId: {}, userId: {}",
                            groupBuyActivityDiscountVO.getActivityName(), tagId, requestParameter.getUserId());
                }
            }
        }
        dynamicContext.setEnable(enable);

        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> get(
            MarketProductEntity requestParameter, DefaultActivityStrategyFactory.DynamicConfig dynamicContext) {
        return marketNode;
    }
}
