package org.example.infrastructure.adapter.port;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.example.domain.trade.adapter.port.ITradePort;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.valobj.NotifyTypeEnumVO;
import org.example.infrastructure.event.RocketMQEventPublisher;
import org.example.infrastructure.gateway.GroupBuyNotifyService;
import org.example.infrastructure.redis.IRedisService;
import org.example.types.enums.NotifyTaskHTTPEnumVO;
import org.redisson.api.RLock;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 交易端口实现（基础设施层）
 * <p>
 * 成团回调的执行端：加分布式锁避免多实例重复回调，按回调方式分发。
 * </p>
 */
@Slf4j
@Service
public class TradePort implements ITradePort {

    @Resource
    private GroupBuyNotifyService groupBuyNotifyService;
    @Resource
    private IRedisService redisService;
    @Resource
    private RocketMQEventPublisher publisher;

    @Override
    public String groupBuyNotify(NotifyTaskEntity notifyTask) throws Exception {
        RLock lock = redisService.getLock(notifyTask.lockKey());
        try {
            // 服务会部署到多台应用服务器上，这里加锁做最后一道防线
            // 不等待（waitTime=0）：抢不到立刻返回，避免排队后拿到锁又发一次造成重复回调
            if (lock.tryLock(0, 0, TimeUnit.SECONDS)) {
                try {
                    // 回调方式 HTTP
                    if (NotifyTypeEnumVO.HTTP.getCode().equals(notifyTask.getNotifyType())) {
                        // 无效的 notifyUrl 则直接返回成功
                        if (StringUtils.isBlank(notifyTask.getNotifyUrl()) || "暂无".equals(notifyTask.getNotifyUrl())) {
                            return NotifyTaskHTTPEnumVO.SUCCESS.getCode();
                        }
                        groupBuyNotifyService.groupBuyNotify(notifyTask.getNotifyUrl(), notifyTask.getParameterJson());
                        return NotifyTaskHTTPEnumVO.SUCCESS.getCode();
                    }
                    // 回调方式 MQ：按目的地（topic:tag）把成团消息投递到 Broker，由下游系统消费
                    if (NotifyTypeEnumVO.MQ.getCode().equals(notifyTask.getNotifyType())) {
                        publisher.publish(notifyTask.getNotifyMQ(), notifyTask.getParameterJson());
                        return NotifyTaskHTTPEnumVO.SUCCESS.getCode();
                    }
                } finally {
                    if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                        lock.unlock();
                    }
                }
            }
            return NotifyTaskHTTPEnumVO.NULL.getCode();
        } catch (Exception e) {
            log.error("拼团回调-执行异常 uuid:{}", notifyTask.getUuid(), e);
            return NotifyTaskHTTPEnumVO.ERROR.getCode();
        }
    }

}
