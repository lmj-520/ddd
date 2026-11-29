package org.example.domain.activity.service.trial.node;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.thread.QuerySkuVOFromDBThreadTask;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.service.discount.IDiscountCalculateService;
import org.example.domain.activity.service.trial.AbstractGroupBuyMarketSupport;
import org.example.domain.activity.service.trial.factory.DefaultActivityStrategyFactory;
import org.example.types.design.framework.tree.StrategyHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Service
public class MarketNode
        extends AbstractGroupBuyMarketSupport<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> {

    @Autowired
    private ThreadPoolExecutor threadPoolExecutor;

    @Resource
    private IActivityRepository repository;

    @Resource
    private EndNode endNode;

    @Resource
    private Map<String, IDiscountCalculateService> discountCalculateServiceMap;

    @Override
    protected void mutiThread(MarketProductEntity marketProductEntity, DefaultActivityStrategyFactory.DynamicConfig dynamicConfig) throws ExecutionException, InterruptedException, TimeoutException {
        // 商品查询任务已由 SwitchRoot.mutiThread 与活动查询一并提交（并行执行），这里只取结果
        FutureTask<SkuVO> skuVOFutureTask = dynamicConfig.getSkuFutureTask();
        if (null == skuVOFutureTask) {
            // 兜底：上下文里没有任务时（如单独调用本节点）才自行提交
            skuVOFutureTask = new FutureTask<>(new QuerySkuVOFromDBThreadTask(
                    marketProductEntity.getGoodsId(), repository));
            threadPoolExecutor.execute(skuVOFutureTask);
        }

        dynamicConfig.setSkuVO(skuVOFutureTask.get(3, TimeUnit.SECONDS));
    }

    @Override
    protected TrialBalanceEntity doApply(MarketProductEntity requestParameter, DefaultActivityStrategyFactory.DynamicConfig dynamicContext) throws Exception {
        log.info("营销节点 - 准备计算折扣，商品:{}，活动:{}" ,
                requestParameter.getGoodsId(),
                dynamicContext.getGroupBuyActivityDiscountVO().getActivityId());

        // 1. 取上下文数据：活动折扣配置 + 商品信息
        GroupBuyActivityDiscountVO groupBuyActivityDiscountVO = dynamicContext.getGroupBuyActivityDiscountVO();
        if (null == groupBuyActivityDiscountVO) {
            return router(requestParameter, dynamicContext);
        }
        GroupBuyDiscount groupBuyDiscount = groupBuyActivityDiscountVO.getGroupBuyDiscount();
        SkuVO skuVO = dynamicContext.getSkuVO();
        if (null == groupBuyDiscount || null == skuVO) {
            return router(requestParameter, dynamicContext);
        }

        // 2. 按 marketPlan 路由到对应的折扣计算策略
        IDiscountCalculateService discountCalculateService = discountCalculateServiceMap.get(groupBuyDiscount.getMarketPlan());
        if (null == discountCalculateService) {
            log.error("折扣计算策略不存在，marketPlan:{}，支持类型:{}",
                    groupBuyDiscount.getMarketPlan(), discountCalculateServiceMap.keySet());
            throw new AppException(ResponseCode.E0001.getCode(), ResponseCode.E0001.getInfo());
        }

        // 3. 优惠试算：算出支付金额，优惠金额 = 原价 - 支付价
        BigDecimal payPrice = discountCalculateService.calculate(requestParameter.getUserId(), skuVO.getOriginalPrice(), groupBuyDiscount);
        dynamicContext.setPayPrice(payPrice);
        dynamicContext.setDeductionPrice(skuVO.getOriginalPrice().subtract(payPrice));

        log.info("折扣计算完成，方式:{}，商品:{}，原价:{}，优惠:{}，支付价:{}",
                groupBuyDiscount.getMarketPlan(), skuVO.getGoodsId(), skuVO.getOriginalPrice(),
                dynamicContext.getDeductionPrice(), payPrice);

        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> get(MarketProductEntity requestParameter, DefaultActivityStrategyFactory.DynamicConfig dynamicContext) {
        return endNode;
    }
}
