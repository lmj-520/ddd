package org.example.types.design.framework.tree;

/**
 * 策略处理器
 */
public interface StrategyHandler<T, D, R> {
    StrategyHandler DEFAULT = (t, d) -> null;

    R apply(T requestParameter, D dynamicContext) throws Exception;
}
