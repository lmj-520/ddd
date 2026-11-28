package org.example.trigger.listener;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.spring.annotation.MessageModel;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQPushConsumerLifecycleListener;
import org.example.domain.activity.service.admin.IActivityConfigEvictor;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;

/**
 * 活动配置变更广播消费者
 * <p>
 * 收到"配置已变更"广播后，只清本实例的 L1 本地缓存。
 * </p>
 * <p>
 * 用 RocketMQ 的广播模式（BROADCASTING）替代 RabbitMQ 的"每实例一个队列"：
 * 广播模式下同组的所有实例都会收到同一条消息，各自清掉自己的本地缓存；
 * 集群模式下只有一台实例收到，就会出现"配置有时生效有时不生效"。
 * </p>
 * <p>
 * 这里只清本地、不再转发：转发会变成 A 发 → B 收 → B 发 → C 收 …… 的无限广播风暴。
 * </p>
 * <p>
 * 广播模式必须保证每个实例的 clientId 唯一，否则会复用同一个 MQClientInstance，
 * 消费位点（本地文件）也会串。这里在 prepareStart 阶段把 instanceName 设为
 * 进程号 + 主机名，与原 RabbitMQ 每实例一个队列的思路一致。
 * </p>
 */
@Slf4j
@Component
@RocketMQMessageListener(
        topic = "${mq.topic}",
        consumerGroup = "group_buy_config_changed_consumer",
        selectorExpression = "${mq.tag.activity-config-changed}",
        messageModel = MessageModel.BROADCASTING
)
public class ActivityConfigChangeListener implements RocketMQListener<String>, RocketMQPushConsumerLifecycleListener {

    @Resource
    private IActivityConfigEvictor activityConfigEvictor;

    @Override
    public void onMessage(String message) {
        try {
            Long activityId = Long.valueOf(message);
            activityConfigEvictor.evictLocal(activityId);
            log.info("收到活动配置变更广播，已清理本地缓存 activityId:{}", activityId);
        } catch (Exception e) {
            // 监听线程里抛异常会被容器反复重试，必须自己兜住
            log.warn("处理活动配置变更广播失败 message:{}", message, e);
        }
    }

    /**
     * 消费者启动前的定制钩子：在 consumer.start() 之前执行
     * <p>
     * 广播模式下 RocketMQ 不会自动把 instanceName 改成进程号（集群模式才会），
     * 多个实例若都用默认的 DEFAULT，clientId 会相同 → 复用同一个 MQClientInstance，
     * 本地消费位点文件也会共用一份，广播就变成了「只有一台实例收到」。
     * </p>
     */
    @Override
    public void prepareStart(DefaultMQPushConsumer consumer) {
        consumer.setInstanceName(instanceId());
    }

    /**
     * 实例标识：进程号 + 主机名，同一主机跑多个实例也不会撞名
     */
    private String instanceId() {
        return ManagementFactory.getRuntimeMXBean().getName().replaceAll("[^a-zA-Z0-9-]", "-");
    }

}
