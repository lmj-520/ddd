package org.example.trigger.listener;

import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 成团消息监听
 * <p>
 * 拼团成团后由服务端投递消息到 Broker，下游系统消费后做后续处理；
 * 本工程内保留一个监听器用于验证消息链路是否打通。
 * </p>
 * <p>
 * 集群消费（默认）：同一 consumerGroup 下多个实例竞争消费一条消息，只有一个实例处理，
 * 适合「成团事件」这种只需要被处理一次的消息。
 * </p>
 * <p>
 * 注意：consumerGroup / topic 的字面量必须与配置项
 * rocketmq.consumer.listeners.&lt;consumerGroup&gt;.&lt;topic&gt; 的键名一致，
 * 否则降级开关关不掉，服务端未部署时应用启动会失败。
 * </p>
 */
@Slf4j
@Component
@RocketMQMessageListener(
        topic = "${mq.topic}",
        consumerGroup = "group_buy_team_success_consumer",
        selectorExpression = "${mq.tag.team-success}"
)
public class TeamSuccessTopicListener implements RocketMQListener<String> {

    @Override
    public void onMessage(String message) {
        log.info("接收消息（组队成功）:{}", message);
    }

}
