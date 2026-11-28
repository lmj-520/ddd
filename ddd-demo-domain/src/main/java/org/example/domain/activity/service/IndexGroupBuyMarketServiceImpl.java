package org.example.domain.activity.service;

import org.example.api.dto.GoodsMarketRequestDTO;
import org.example.api.dto.GoodsMarketResponseDTO;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.service.trial.factory.DefaultActivityStrategyFactory;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class IndexGroupBuyMarketServiceImpl implements IIndexGroupBuyMarketService {

    @Autowired
    private DefaultActivityStrategyFactory defaultActivityStrategyFactory;

    @Override
    public TrialBalanceEntity indexMarketTrial(MarketProductEntity marketProductEntity) throws Exception {
        // 门面入口：从工厂拿到责任树根节点，传入原料单 + 空篮子，树内各节点负责填充上下文并返回试算结果
        return defaultActivityStrategyFactory.strategyHandler()
                .apply(marketProductEntity, new DefaultActivityStrategyFactory.DynamicConfig());
    }

    @Override
    public GoodsMarketResponseDTO queryMarketConfig(GoodsMarketRequestDTO requestDTO) throws Exception {
        TrialBalanceEntity trialBalanceEntity = indexMarketTrial(MarketProductEntity.builder()
                .userId(requestDTO.getUserId())
                .source(requestDTO.getSource())
                .channel(requestDTO.getChannel())
                .goodsId(requestDTO.getGoodsId())
                .activityId(requestDTO.getActivityId())
                .build());
        if (null == trialBalanceEntity) {
            throw new AppException(ResponseCode.E0002.getCode(), ResponseCode.E0002.getInfo());
        }
        return buildMarketConfig(trialBalanceEntity);
    }

    /**
     * 试算结果 → 对外营销配置
     */
    private GoodsMarketResponseDTO buildMarketConfig(TrialBalanceEntity trialBalanceEntity) {
        GroupBuyActivityDiscountVO activityDiscountVO = trialBalanceEntity.getGroupBuyActivityDiscountVO();
        return GoodsMarketResponseDTO.builder()
                .activityId(null != activityDiscountVO ? activityDiscountVO.getActivityId() : null)
                .goodsId(trialBalanceEntity.getGoodsId())
                .goodsName(trialBalanceEntity.getGoodsName())
                .originalPrice(trialBalanceEntity.getOriginalPrice())
                .imageUrl(trialBalanceEntity.getImageUrl())
                .source(trialBalanceEntity.getSource())
                .channel(trialBalanceEntity.getChannel())
                .deductionPrice(trialBalanceEntity.getDeductionPrice())
                .payPrice(trialBalanceEntity.getPayPrice())
                .targetCount(trialBalanceEntity.getTargetCount())
                .startTime(trialBalanceEntity.getStartTime())
                .endTime(trialBalanceEntity.getEndTime())
                .isVisible(trialBalanceEntity.getIsVisible())
                .isEnable(trialBalanceEntity.getIsEnable())
                .build();
    }

}
