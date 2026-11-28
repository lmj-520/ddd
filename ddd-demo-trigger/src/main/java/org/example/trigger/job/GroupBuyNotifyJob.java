package org.example.trigger.job;

import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.service.ITradeTaskService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 拼团结算回调定时任务
 * <p>
 * 成团后的回调走两条通道：
 * 1. 立即通道——结算时线程池异步触发（快）；
 * 2. 定时通道——本任务，捞取 notify_task 里未完成的任务全量补偿（稳）。
 * <p>
 * 任务部署在多台机器上会重复执行，所以用一把全局分布式锁做抢占：
 * 谁抢到谁执行，其余机器直接跳过。
 */
@Slf4j
@Service
public class GroupBuyNotifyJob {

    /** 全局调度锁 key：一台机器执行即可 */
    private static final String JOB_LOCK_KEY = "group_buy_market_notify_job_exec";

    @Resource
    private ITradeTaskService tradeTaskService;

    @Resource
    private RedissonClient redissonClient;

    /**
     * 每分钟执行一次，捞取 notify_task 中 notify_status 为 0（初始）或 2（重试）的任务补偿回调
     * <p>
     * 调度频率提高是为了缩短失败回调的补偿延迟；同一实例内 Spring 调度线程池默认单线程，
     * 上一轮没跑完时下一轮不会并发执行，跨实例则由下面这把全局锁保证只有一台在扫。
     * </p>
     */
    @Scheduled(cron = "0 * * * * ?")
    public void exec() {
        log.info("拼团结算-定时回调任务开始");
        RLock lock = redissonClient.getLock(JOB_LOCK_KEY);
        try {
            // 不等待抢锁：抢不到说明别的机器正在执行，本轮直接跳过
            boolean isLocked = lock.tryLock(0, 0, TimeUnit.SECONDS);
            if (!isLocked) {
                log.info("拼团结算-定时回调任务未抢到锁，本轮跳过");
                return;
            }
            Map<String, Integer> result = tradeTaskService.execSettlementNotifyJob();
            log.info("拼团结算-定时回调任务完成 result:{}", JSON.toJSONString(result));
        } catch (Exception e) {
            log.error("拼团结算-定时回调任务失败", e);
        } finally {
            if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

}
