package org.example.trigger.job;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.service.ITradeTaskService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 回调任务表清理定时任务
 * <p>
 * notify_task 是本地消息表，只增不减——回调成功的记录会一直堆积，
 * 跑一年就是几百万行垃圾。本任务定期删除「已完成且超过保留期」的记录。
 * </p>
 * <p>
 * 与回调补偿任务（GroupBuyNotifyJob）刻意分开：
 * 1. 独立锁 key——清理是重操作（大批量 DELETE），不能和回调补偿抢同一把锁，
 *    否则清理跑慢会挤掉当分钟的回调补偿；
 * 2. 独立 cron——清理放在业务低峰期跑，回调补偿则是每分钟跑。
 * </p>
 */
@Slf4j
@Service
public class NotifyTaskCleanJob {

    /** 清理任务独立锁 key：与回调补偿任务互不干扰 */
    private static final String JOB_LOCK_KEY = "group_buy_market_notify_task_clean_job_exec";

    @Resource
    private ITradeTaskService tradeTaskService;

    @Resource
    private RedissonClient redissonClient;

    /**
     * 每天凌晨 3 点执行一次，清理 30 天前已完成的回调任务记录
     * <p>
     * 多实例部署下用全局分布式锁保证只有一台在跑；
     * 抢不到锁直接跳过，等第二天下一台机器再清理。
     * </p>
     */
    @Scheduled(cron = "0 0 3 * * ?")
    public void exec() {
        log.info("回调任务清理-定时任务开始");
        RLock lock = redissonClient.getLock(JOB_LOCK_KEY);
        try {
            boolean isLocked = lock.tryLock(0, 0, TimeUnit.SECONDS);
            if (!isLocked) {
                log.info("回调任务清理-未抢到锁，本轮跳过");
                return;
            }
            int cleanCount = tradeTaskService.cleanExpiredNotifyTask();
            log.info("回调任务清理-定时任务完成 清理条数:{}", cleanCount);
        } catch (Exception e) {
            log.error("回调任务清理-定时任务失败", e);
        } finally {
            if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

}
