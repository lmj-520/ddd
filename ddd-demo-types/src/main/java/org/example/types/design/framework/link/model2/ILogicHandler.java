package org.example.types.design.framework.link.model2;

/**
 * 责任链节点处理器（model2：拓扑由链表容器持有）
 *
 * @param <T> 请求参数
 * @param <D> 链上共享的动态上下文
 * @param <R> 链的返回结果
 */
public interface ILogicHandler<T, D, R> {

    /**
     * 处理本节点的规则
     *
     * @param requestParameter 请求参数
     * @param dynamicContext   链上共享的动态上下文
     * @return 返回 null 表示本节点处理完毕，由链表继续遍历下一个节点；
     * 返回非 null 表示链在此终止，该结果即为整条链的返回值
     */
    R apply(T requestParameter, D dynamicContext) throws Exception;

    /**
     * 走到下一个责任链节点。
     * 默认返回 null，实际的节点遍历由 {@link BusinessLinkedList} 驱动。
     */
    default R next(T requestParameter, D dynamicContext) {
        return null;
    }
}
