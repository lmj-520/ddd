package org.example.types.design.framework.tree;

/**
 * 策略映射器
 * @param <T>
 * @param <D>
 * @param <R>
 */
public interface StrategyMapper<T,D,R>{
    StrategyHandler<T,D,R> get(T requestParameter, D dynamicContext);
}
