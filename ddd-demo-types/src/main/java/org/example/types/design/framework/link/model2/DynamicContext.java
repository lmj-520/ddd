package org.example.types.design.framework.link.model2;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 链通用动态上下文（model2 配套组件，源码 cn.bugstack.types.context.DynamicContext 同构）
 * <p>
 * 每次请求 new 一个实例：链上节点「边走边写」，链外调用方在链跑完后可读。
 * 节点与链本身无状态，状态全部寄存在这里。
 * </p>
 */
public class DynamicContext {

    private final Map<String, Object> keyStrDataMap = new ConcurrentHashMap<>();

    public void setData(String key, Object value) {
        keyStrDataMap.put(key, value);
    }

    @SuppressWarnings("unchecked")
    public <V> V getData(String key) {
        return (V) keyStrDataMap.get(key);
    }
}
