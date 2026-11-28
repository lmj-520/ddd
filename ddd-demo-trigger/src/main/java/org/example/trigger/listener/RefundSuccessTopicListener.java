package org.example.trigger.listener;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.service.ITradeRefundOrderService;
import org.springframework.stereotype.Component;

import com.alibaba.fastjson.JSON;

/**
 * 退单成功消息监听
 * <p>
 * 退单成功后由服务端投递消息到 Broker，本消费者据此把团的名额退回去。
 * </p>
 * <p>
 * 为什么要走 MQ 而不是退单事务里直接退号：
 * </p>
 * <ol>
 *     <li>退单落库（明细置退单态 + 团计数回退）与库存退号不在同一事务边界里，
 *         Redis 与 MySQL 本来就无法同事务，用消息串起来才有最终一致性；</li>
 *     <li>消息可以重投，失败重试由 MQ 兜住，比在业务线程里自己造重试轮次更简单。</li>
 * </ol>
 * <p>
 * 幂等由仓储层的订单级分布式锁保证（同一订单只退一次号），
 * 所以这里重复消费是安全的。
 * </p>
 */
@Slf4j
@Component
@RocketMQMessageListener(
        topic = "${mq.topic}",
        consumerGroup = "group_buy_team_refund_consumer",
        selectorExpression = "${mq.tag.team-refund}"
)
public class RefundSuccessTopicListener implements RocketMQListener<String> {

    @Resource
    private ITradeRefundOrderService tradeRefundOrderService;

    @Override
    public void onMessage(String message) {
        log.info("接收消息（退单成功）:{}", message);
        TeamRefundSuccess teamRefundSuccess = JSON.parseObject(message, TeamRefundSuccess.class);
        try {
            tradeRefundOrderService.restoreTeamLockStock(teamRefundSuccess);
        } catch (Exception e) {
            log.error("接收消息（退单成功）- 恢复拼团队伍锁单量失败:{}", message, e);
            // 抛异常，消息会重试；仓储层有幂等锁，重试不会重复退号
            throw new RuntimeException(e);
        }
    }

}
