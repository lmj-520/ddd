package org.example.domain.activity.service.trial;


import org.example.domain.activity.repository.IActivityRepository;
import org.example.types.design.framework.tree.AbstractMultiThreadStrategyRouter;
import org.example.types.design.framework.tree.AbstractStrategyRouter;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

public abstract class AbstractGroupBuyMarketSupport<MarketProductEntity,DynamicConfig, TrialBalanceEntity>
        extends AbstractMultiThreadStrategyRouter<MarketProductEntity,DynamicConfig, TrialBalanceEntity> {

    protected int timeout=500;

    @Autowired
    protected IActivityRepository repository;
    @Override
    protected void mutiThread(MarketProductEntity marketProductEntity, DynamicConfig dynamicConfig) throws ExecutionException, InterruptedException, TimeoutException {

    }
}
