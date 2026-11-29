package org.example.domain.activity.service.trial.factory;

import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.service.trial.node.RootNode;
import org.example.types.design.framework.tree.StrategyHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.concurrent.FutureTask;

@Service
public class DefaultActivityStrategyFactory {

    private final RootNode rootNode;

    public DefaultActivityStrategyFactory(RootNode rootNode) {
        this.rootNode = rootNode;
    }

    public StrategyHandler<MarketProductEntity, DynamicConfig, TrialBalanceEntity> strategyHandler() {
        return rootNode;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class DynamicConfig {
        /** 拼团活动 + 折扣配置 */
        private GroupBuyActivityDiscountVO groupBuyActivityDiscountVO;
        /** 商品信息 */
        private SkuVO skuVO;
        /** 商品查询任务：由 SwitchRoot 提前提交，MarketNode 直接取结果，避免两段串行等待 */
        private FutureTask<SkuVO> skuFutureTask;
        /** 优惠金额（原价 - 支付价） */
        private BigDecimal deductionPrice;
        /** 支付金额（优惠后价格） */
        private BigDecimal payPrice;
        /** 是否可参与：活动未配人群限制、或用户命中人群时为 true */
        private Boolean enable;
    }

}
