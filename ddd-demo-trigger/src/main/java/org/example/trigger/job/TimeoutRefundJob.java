package org.example.trigger.job;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.service.ITradeRefundOrderService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 超时未支付订单退单定时任务
 * <p>
 * 用户下单后一直不支付，名额会被长期占用，团也就永远凑不齐。
 * 本任务定期扫描「已过期且未支付」的订单并自动退单，把名额还回团里。
 * </p>
 * <p>
 * 任务部署在多台机器上会重复执行，所以用一把全局分布式锁做抢占：
 * 谁抢到谁执行，其余机器直接跳过。
 * </p>
 */
@Slf4j
@Service
public class TimeoutRefundJob {

    /** 全局调度锁 key：一台机器执行即可 */
    private static final String JOB_LOCK_KEY = "group_buy_market_timeout_refund_job_exec";

    @Resource
    private ITradeRefundOrderService tradeRefundOrderService;

    @Resource
    private RedissonClient redissonClient;

    /**
     * 每分钟执行一次，扫描超时未支付订单并退单
     */
    @Scheduled(cron = "0 * * * * ?")
    public void exec() {
        log.info("拼团退单-超时未支付订单扫描任务开始");
        RLock lock = redissonClient.getLock(JOB_LOCK_KEY);
        try {
            // 最多等 3 秒抢锁：抢不到说明别的机器正在执行，本轮直接跳过
            boolean isLocked = lock.tryLock(3, 60, TimeUnit.SECONDS);
            if (!isLocked) {
                log.info("拼团退单-超时未支付订单扫描任务未抢到锁，本轮跳过");
                return;
            }

            List<GroupBuyOrderDetailVO> timeoutOrderList = tradeRefundOrderService.queryTimeoutUnpaidOrderList();
            if (null == timeoutOrderList || timeoutOrderList.isEmpty()) {
                log.info("拼团退单-未发现超时未支付订单");
                return;
            }
            log.info("拼团退单-超时未支付订单数量:{}", timeoutOrderList.size());

            int successCount = 0;
            int failCount = 0;
            for (GroupBuyOrderDetailVO orderDetail : timeoutOrderList) {
                try {
                    tradeRefundOrderService.refundOrder(TradeRefundCommandEntity.builder()
                            .userId(orderDetail.getUserId())
                            .outTradeNo(orderDetail.getOutTradeNo())
                            .source(orderDetail.getSource())
                            .channel(orderDetail.getChannel())
                            .build());
                    successCount++;
                    log.info("拼团退单-超时订单退单成功 userId:{} outTradeNo:{}",
                            orderDetail.getUserId(), orderDetail.getOutTradeNo());
                } catch (Exception e) {
                    // 单笔失败不影响其余订单，下一轮再试
                    failCount++;
                    log.error("拼团退单-超时订单退单失败 userId:{} outTradeNo:{}",
                            orderDetail.getUserId(), orderDetail.getOutTradeNo(), e);
                }
            }
            log.info("拼团退单-超时未支付订单扫描任务完成 success:{} fail:{}", successCount, failCount);
        } catch (Exception e) {
            log.error("拼团退单-超时未支付订单扫描任务失败", e);
        } finally {
            if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

}
