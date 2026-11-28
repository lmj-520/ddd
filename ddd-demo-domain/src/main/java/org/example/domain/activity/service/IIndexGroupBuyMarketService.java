package org.example.domain.activity.service;

import org.example.api.dto.GoodsMarketRequestDTO;
import org.example.api.dto.GoodsMarketResponseDTO;
import org.example.domain.activity.model.entity.MarketProductEntity;
import org.example.domain.activity.model.entity.TrialBalanceEntity;

public interface IIndexGroupBuyMarketService {

    /**
     * 营销优惠试算
     * <p>
     * 活动不存在或未生效时责任树提前终止，返回 null。
     * </p>
     */
    TrialBalanceEntity indexMarketTrial(MarketProductEntity marketProductEntity) throws Exception;

    /**
     * 查询营销配置（对外入口）
     * <p>
     * 与试算的差别：活动不存在或未生效时抛业务异常，而不是返回空结果，
     * 并把试算结果翻译成对外应答。
     * </p>
     */
    GoodsMarketResponseDTO queryMarketConfig(GoodsMarketRequestDTO requestDTO) throws Exception;

}
