package org.example.types.design.framework.tree;

import lombok.Getter;
import lombok.Setter;


public abstract class AbstractMultiThreadStrategyRouter<T, D, R>
        implements StrategyMapper<T, D, R>, StrategyHandler<T, D, R> {
    @Getter
    @Setter
    protected StrategyHandler<T, D, R> defaultStrategyHandler = StrategyHandler.DEFAULT;

    public R router(T requestParameter, D dynamicContext) throws Exception {
        StrategyHandler<T, D, R> strategyHandler = get(requestParameter, dynamicContext);
        if (null != strategyHandler)
            return strategyHandler.apply(requestParameter, dynamicContext);
        return defaultStrategyHandler.apply(requestParameter, dynamicContext);
    }

    @Override
    public R apply(T requestParameter, D dynamicContext) throws Exception {
        mutiThread(requestParameter, dynamicContext);
        return doApply(requestParameter, dynamicContext);
    }

    // 2. 抽象方法：多线程逻辑，子类必须实现
    protected abstract void mutiThread(T requestParameter, D dynamicContext) throws Exception;

    // 3. 抽象方法：真正业务逻辑，子类必须实现
    protected abstract R doApply(T requestParameter, D dynamicContext) throws Exception;
}

