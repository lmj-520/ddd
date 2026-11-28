package org.example.types.design.framework.link.model2;

/**
 * 业务责任链：按装配顺序依次执行各节点的规则
 * <p>
 * 遍历由链表驱动（while 循环），而不是节点递归驱动；
 * 节点返回 null 继续下一个，返回非 null 链在此终止。
 * </p>
 *
 * @param <T> 请求参数
 * @param <D> 链上共享的动态上下文
 * @param <R> 链的返回结果
 */
public class BusinessLinkedList<T, D, R> extends LinkedList<ILogicHandler<T, D, R>>
        implements ILogicHandler<T, D, R> {

    public BusinessLinkedList(String name) {
        super(name);
    }

    @Override
    public R apply(T requestParameter, D dynamicContext) throws Exception {
        Node<ILogicHandler<T, D, R>> node = first;
        while (null != node) {
            R result = node.item.apply(requestParameter, dynamicContext);
            if (null != result) {
                // 节点返回了结果，链在此终止
                return result;
            }
            node = node.next;
        }
        return null;
    }
}
