package org.example.domain.activity.service.admin;

/**
 * 活动配置缓存失效器（领域层声明能力，基础设施层实现）
 * <p>
 * 触发层（消费者）只依赖领域接口，不直接依赖基础设施层的缓存组件。
 * </p>
 */
public interface IActivityConfigEvictor {

    /**
     * 只失效本实例的本地缓存（L1）
     * <p>
     * 收到"配置变更"广播时使用：只清自己这一份，绝不转发，
     * 否则会形成无限广播风暴。
     * </p>
     *
     * @param activityId 活动ID
     */
    void evictLocal(Long activityId);

}
