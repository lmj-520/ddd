package org.example.types.design.framework.link.model2;

/**
 * 链式结构（model2）：链的拓扑由本结构持有，节点对象自身不保存 next 指针。
 * <p>
 * 因此同一个 handler 实例可以被放进多条链而不会互相覆盖，
 * 这也是它与 model1（{@link org.example.types.design.framework.link.model1.AbstractLogicLink}
 * 节点自己持有 next 指针）的主要差别。
 * </p>
 *
 * @param <E> 链元素类型
 */
public class LinkedList<E> implements ILink<E> {

    private final String name;

    private int size;

    Node<E> first;

    Node<E> last;

    public LinkedList(String name) {
        this.name = name;
    }

    static class Node<E> {

        E item;

        Node<E> prev;

        Node<E> next;

        Node(E item) {
            this.item = item;
        }
    }

    @Override
    public boolean add(E element) {
        return addLast(element);
    }

    @Override
    public boolean addFirst(E element) {
        linkFirst(element);
        return true;
    }

    @Override
    public boolean addLast(E element) {
        linkLast(element);
        return true;
    }

    @Override
    public boolean remove(Object o) {
        if (null == o) {
            return false;
        }
        for (Node<E> node = first; null != node; node = node.next) {
            if (o.equals(node.item)) {
                unlink(node);
                return true;
            }
        }
        return false;
    }

    @Override
    public E get(int index) {
        Node<E> node = node(index);
        return null == node ? null : node.item;
    }

    @Override
    public void printLinkList() {
        System.out.println("[" + name + "]");
        for (Node<E> node = first; null != node; node = node.next) {
            System.out.println("  -> " + node.item);
        }
    }

    public int size() {
        return size;
    }

    public String getName() {
        return name;
    }

    Node<E> node(int index) {
        if (index < 0 || index >= size) {
            return null;
        }
        if (index < (size >> 1)) {
            Node<E> node = first;
            for (int i = 0; i < index; i++) {
                node = node.next;
            }
            return node;
        }
        Node<E> node = last;
        for (int i = size - 1; i > index; i--) {
            node = node.prev;
        }
        return node;
    }

    void linkFirst(E element) {
        Node<E> node = new Node<>(element);
        node.next = first;
        if (null == first) {
            last = node;
        } else {
            first.prev = node;
        }
        first = node;
        size++;
    }

    void linkLast(E element) {
        Node<E> node = new Node<>(element);
        node.prev = last;
        if (null == last) {
            first = node;
        } else {
            last.next = node;
        }
        last = node;
        size++;
    }

    E unlink(Node<E> node) {
        E element = node.item;
        Node<E> next = node.next;
        Node<E> prev = node.prev;
        if (null == prev) {
            first = next;
        } else {
            prev.next = next;
        }
        if (null == next) {
            last = prev;
        } else {
            next.prev = prev;
        }
        node.item = null;
        node.next = null;
        node.prev = null;
        size--;
        return element;
    }
}
