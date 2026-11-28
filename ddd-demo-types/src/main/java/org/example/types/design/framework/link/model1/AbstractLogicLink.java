package org.example.types.design.framework.link.model1;

/**
 * 责任链抽象骨架（model1）
 * <p>
 * 「下一个节点」存在节点自己的实例字段里，由此带来 model1 的三个固有特征：
 * <ul>
 *   <li>流式装配：appendNext 返回新挂的节点，一行代码串起整条链；</li>
 *   <li>节点有状态：next 是实例字段，同一实例被二次 appendNext 会覆盖上一次的挂接，
 *       因此同一个节点实例不能同时出现在多条链上（Spring 单例下尤需注意）；</li>
 *   <li>尾节点收口：尾节点的 next 为 null，若照模板调用 next() 会 NPE，
 *       尾节点必须直接 return 结果（或抛异常终止）。</li>
 * </ul>
 * model2（见 {@link org.example.types.design.framework.link.model2} 包）
 * 把链拓扑从节点搬到了 LinkedList 容器上，解决了后两个问题。
 * </p>
 *
 * @param <T> 请求参数
 * @param <D> 链上共享的动态上下文
 * @param <R> 链的返回结果
 */
public abstract class AbstractLogicLink<T, D, R> implements ILogicLink<T, D, R> {

    private ILogicLink<T, D, R> next;

    @Override
    public ILogicLink<T, D, R> appendNext(ILogicLink<T, D, R> next) {
        this.next = next;
        return next;
    }

    /**
     * 交给下一个节点继续处理。
     * 尾节点没有下一个节点，调用本方法会抛 NPE，尾节点必须直接返回结果。
     */
    protected R next(T requestParameter, D dynamicContext) throws Exception {
        return next.apply(requestParameter, dynamicContext);
    }
}
