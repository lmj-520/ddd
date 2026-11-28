package org.example.infrastructure.cache;

import jakarta.annotation.Resource;
import org.example.domain.activity.service.admin.IActivityConfigEvictor;
import org.springframework.stereotype.Component;

/**
 * 活动配置缓存失效器 - 本地缓存实现
 * <p>
 * 把领域接口适配到基础设施层的缓存组件，触发层只依赖领域接口。
 * </p>
 */
@Component
public class CacheActivityConfigEvictor implements IActivityConfigEvictor {

    @Resource
    private ActivityConfigCache activityConfigCache;

    @Override
    public void evictLocal(Long activityId) {
        activityConfigCache.evictLocal(activityId);
    }

}
