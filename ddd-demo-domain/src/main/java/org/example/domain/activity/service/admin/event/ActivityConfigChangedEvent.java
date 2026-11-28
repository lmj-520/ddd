package org.example.domain.activity.service.admin.event;

/**
 * 活动配置变更事件
 * <p>
 * 在事务中发布，在事务提交后（AFTER_COMMIT）才消费：
 * 缓存失效与广播必须等数据库提交成功后再做。
 * </p>
 * <p>
 * 反例：如果在事务内就广播，其他实例收到通知后立刻查库，
 * 此时本事务还没提交，读到的是旧值 → 旧值被重新写进缓存，
 * 且缓存 TTL 内不会自动纠正 → 表现为"改了配置却不生效"，极难排查。
 * </p>
 *
 * @param activityId 活动ID
 */
public record ActivityConfigChangedEvent(Long activityId) {
}
