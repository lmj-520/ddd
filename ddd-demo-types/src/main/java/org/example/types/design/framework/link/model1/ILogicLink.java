package org.example.types.design.framework.link.model1;

/**
 * 责任链节点接口（model1：节点即链）
 * <p>
 * model1 的核心特征：每个节点自己持有「下一个节点」的引用，
 * 不存在独立的链容器，链头节点即代表整条链。
 * </p>
 *
 * @param <T> 请求参数
 * @param <D> 链上共享的动态上下文
 * @param <R> 链的返回结果
 */
public interface ILogicLink<T, D, R> {

    /**
     * 处理本节点的规则。节点末尾通过 {@code return next(...)} 交给下一个节点；
     * 返回非 null 结果则整条链在此终止；抛出异常则链中断并向上冒泡。
     */
    R apply(T requestParameter, D dynamicContext) throws Exception;

    /**
     * 挂接下一个节点。返回的是「被挂上去的节点」而不是 this，因此支持流式装配：
     * <pre>{@code
     * nodeA.appendNext(nodeB).appendNext(nodeC).appendNext(nodeD);
     * }</pre>
     * 注意：返回值不是链头，装配完拿链头要从 nodeA 取。
     */
    ILogicLink<T, D, R> appendNext(ILogicLink<T, D, R> next);
}
