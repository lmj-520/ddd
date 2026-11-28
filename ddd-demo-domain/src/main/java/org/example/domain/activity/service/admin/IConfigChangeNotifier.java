package org.example.domain.activity.service.admin;

/**
 * 配置变更通知器（领域层声明能力，基础设施层实现）
 * <p>
 * 领域层不感知消息中间件：只声明"要通知别人配置变了"，
 * 具体用 MQ、Redis 广播还是别的通道，由 infrastructure 决定。
 * </p>
 */
public interface IConfigChangeNotifier {

    /**
     * 广播活动配置变更
     * <p>
     * 广播失败不能抛异常阻断主流程：配置真值已写库，
     * 其他实例即使没收到通知，也会在本地缓存 TTL 到期后重新加载。
     * </p>
     *
     * @param activityId 活动ID
     */
    void notifyActivityConfigChanged(Long activityId);

}
