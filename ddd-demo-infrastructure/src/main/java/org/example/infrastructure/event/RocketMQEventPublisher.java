package org.example.infrastructure.event;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

/**
 * MQ 事件发布器（RocketMQ 实现）
 * <p>
 * 成团消息的统一出口：按 destination（格式 topic:tag）同步投递到 Broker，由下游系统消费。
 * </p>
 * <p>
 * 为什么用同步发送而不是单向异步：
 * 成团通知是业务结算链路的一环，发送失败必须让调用方感知，
 * 由上层任务表负责重试；单向异步会把失败吞掉，只在日志里留一行。
 * </p>
 * <p>
 * 发送失败（Broker 不可达、topic 无路由等）一律抛异常，
 * 调用方按业务语义决定是否重试。
 * </p>
 */
@Slf4j
@Component
public class RocketMQEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    /**
     * 发布消息
     *
     * @param destination 目的地，格式 topic:tag（如 group_buy_market:team_success）
     * @param message     消息体（字符串按原始字节发送，不做 JSON 包装）
     */
    public void publish(String destination, String message) {
        try {
            SendResult sendResult = rocketMQTemplate.syncSend(destination, message);
            // SEND_OK 才是真正落到 Broker；刷盘/同步超时等状态都视为发送失败
            if (SendStatus.SEND_OK != sendResult.getSendStatus()) {
                log.error("发送MQ消息状态异常 destination:{} status:{} message:{}",
                        destination, sendResult.getSendStatus(), message);
                throw new IllegalStateException("RocketMQ 发送失败, destination=" + destination
                        + ", status=" + sendResult.getSendStatus());
            }
            log.info("发送MQ消息成功 destination:{} messageId:{}", destination, sendResult.getMsgId());
        } catch (Exception e) {
            log.error("发送MQ消息失败 destination:{} message:{}", destination, message, e);
            throw e;
        }
    }

}
