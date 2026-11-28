package org.example.infrastructure.event;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.service.admin.IConfigChangeNotifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 配置变更通知器 - RocketMQ 实现
 * <p>
 * 用「广播模式」实现配置变更通知：同一 consumerGroup 下所有实例都能收到同一条消息，
 * 各自清理本实例的本地缓存。
 * </p>
 * <p>
 * 为什么不用集群模式（RabbitMQ 的竞争消费）：集群模式下一条消息只会被组内一个实例消费，
 * 其他实例收不到，表现为「配置有时生效有时不生效」。
 * </p>
 * <p>
 * 广播失败只记录日志不抛出：配置真值已经写库成功，
 * 其他实例即使没收到通知，也会在本地缓存 TTL 到期后重新加载，不会永久不一致。
 * </p>
 */
@Slf4j
@Component
public class RocketMQConfigChangeNotifier implements IConfigChangeNotifier {

    @Resource
    private RocketMQEventPublisher eventPublisher;

    /** 广播目的地：topic:tag */
    @Value("${mq.topic}:${mq.tag.activity-config-changed}")
    private String destination;

    @Override
    public void notifyActivityConfigChanged(Long activityId) {
        if (null == activityId) {
            return;
        }
        try {
            eventPublisher.publish(destination, String.valueOf(activityId));
            log.info("活动配置变更已广播 activityId:{} destination:{}", activityId, destination);
        } catch (Exception e) {
            log.warn("活动配置变更广播失败(不影响本次修改生效) activityId:{}", activityId, e);
        }
    }

}
