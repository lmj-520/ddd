package org.example.types.design.framework.link.model2;

/**
 * 责任链装配器：把一组节点按顺序装配成一条链
 * <p>
 * 装配顺序 = 参数顺序，在构造时就定死。
 * 对比 model1 的流式装配 {@code a.appendNext(b).appendNext(c)}，
 * 这里用一行 varargs 完成同样的工作，且节点无状态、可复用。
 * </p>
 *
 * @param <T> 请求参数
 * @param <D> 链上共享的动态上下文
 * @param <R> 链的返回结果
 */
public class LinkArmory<T, D, R> {

    private final BusinessLinkedList<T, D, R> logicLink;

    public LinkArmory(String name, ILogicHandler<T, D, R>... handlers) {
        this.logicLink = new BusinessLinkedList<>(name);
        for (ILogicHandler<T, D, R> handler : handlers) {
            this.logicLink.add(handler);
        }
    }

    public BusinessLinkedList<T, D, R> getLogicLink() {
        return logicLink;
    }
}
