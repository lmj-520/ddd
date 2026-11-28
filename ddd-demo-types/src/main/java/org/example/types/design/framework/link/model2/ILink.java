package org.example.types.design.framework.link.model2;

/**
 * 链式结构接口
 *
 * @param <E> 链元素类型
 */
public interface ILink<E> {

    boolean add(E element);

    boolean addFirst(E element);

    boolean addLast(E element);

    boolean remove(Object o);

    E get(int index);

    /**
     * 打印链结构，调试用
     */
    void printLinkList();
}
