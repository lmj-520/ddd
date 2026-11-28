package org.example.domain.activity.service.trial.node;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.service.trial.factory.DefaultActivityStrategyFactory;
import org.example.domain.activity.service.trial.AbstractGroupBuyMarketSupport;
import org.example.types.design.framework.tree.StrategyHandler;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class EndNode extends
        AbstractGroupBuyMarketSupport<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> {

    @Override
    protected TrialBalanceEntity doApply(MarketProductEntity requestParameter,
            DefaultActivityStrategyFactory.DynamicConfig dynamicContext) throws Exception {
        GroupBuyActivityDiscountVO groupBuyActivityDiscountVO = dynamicContext.getGroupBuyActivityDiscountVO();
        SkuVO skuVO = dynamicContext.getSkuVO();

        // 封装试算结果：商品信息取自 SkuVO（sku 表），活动信息取自活动折扣 VO（配置查询）
        // isEnable 回传的是责任树上下文中算好的最终标志位（含人群命中结果），
        // 交易域锁单时据此判断该用户能否参与该活动。
        return TrialBalanceEntity.builder()
                .goodsId(skuVO.getGoodsId())
                .goodsName(skuVO.getGoodsName())
                .originalPrice(skuVO.getOriginalPrice())
                .imageUrl(skuVO.getImageUrl())
                .source(skuVO.getSource())
                .channel(skuVO.getChannel())
                .deductionPrice(dynamicContext.getDeductionPrice())
                .payPrice(dynamicContext.getPayPrice())
                .targetCount(groupBuyActivityDiscountVO.getTarget())
                .startTime(groupBuyActivityDiscountVO.getStartTime())
                .endTime(groupBuyActivityDiscountVO.getEndTime())
                .isVisible(groupBuyActivityDiscountVO.isVisible())
                .isEnable(dynamicContext.getEnable())
                .groupBuyActivityDiscountVO(groupBuyActivityDiscountVO)
                .build();
    }

    @Override
    public StrategyHandler<MarketProductEntity, DefaultActivityStrategyFactory.DynamicConfig, TrialBalanceEntity> get(
            MarketProductEntity requestParameter, DefaultActivityStrategyFactory.DynamicConfig dynamicContext) {
        // 叶子节点：路由到这里即终止。返回 default 只是安全兜底，正常流程不会走到
        return defaultStrategyHandler;
    }
}
