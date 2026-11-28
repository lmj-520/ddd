package org.example.domain.trade.service.task;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.adapter.port.ITradePort;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.domain.trade.service.ITradeTaskService;
import org.example.types.enums.NotifyTaskHTTPEnumVO;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 拼团交易任务服务
 * <p>
 * 成团回调的「执行端」：从本地消息表 notify_task 捞出待执行的回调任务，
 * 逐个发起回调，并按回调结果推进任务状态机。
 * </p>
 * <p>
 * 回调任务状态机（notify_status）：
 * 0 初始 → 4 处理中 → 1 完成 / 2 重试 → （重试超限）3 失败
 * </p>
 * <p>
 * 两条通道（立即回调、定时任务）共用同一段执行逻辑，发之前都要先 CAS 抢占任务：
 * 数据库层用 version 做裁决，只有影响行数为 1 的一方才有资格真正发出去，
 * 另一方直接跳过。这样即便两个通道同时看到同一条任务，也只会发一次。
 * </p>
 */
@Slf4j
@Service
public class TradeTaskService implements ITradeTaskService {

    /** 重试次数上限：notify_count 超过该值仍失败，则任务置为失败不再重试 */
    private static final int MAX_RETRY_COUNT = 4;

    /** 僵死任务回收阈值（分钟）：抢占后超过这个时间还没回写，视为执行方已崩溃 */
    private static final int RECLAIM_TIMEOUT_MINUTES = 10;

    /** 清理保留期（天）：已完成且更新时间超过这个天数的回调任务记录会被清掉 */
    private static final int CLEAN_KEEP_DAYS = 30;

    /** 清理单批行数：分批删除，避免一次删太多造成长事务与大量行锁 */
    private static final int CLEAN_BATCH_SIZE = 500;

    /** 清理单次上限（行）：防止一次任务删太久，把数据库压力打满 */
    private static final int CLEAN_MAX_ROWS = 10000;

    @Resource
    private ITradeRepository repository;

    @Resource
    private ITradePort port;

    @Override
    public Map<String, Integer> execSettlementNotifyJob() throws Exception {
        log.info("拼团交易-执行结算通知任务");

        // 先回收僵死任务：上一轮抢占成功但执行方崩溃，任务卡在「处理中 4」，退回重试态
        Date deadline = new Date(System.currentTimeMillis() - RECLAIM_TIMEOUT_MINUTES * 60L * 1000L);
        int reclaimCount = repository.reclaimTimeoutNotifyTask(deadline);
        if (reclaimCount > 0) {
            log.info("拼团交易-回收僵死回调任务 count:{}", reclaimCount);
        }

        // 查询未执行任务（初始态 0 + 重试态 2）
        List<NotifyTaskEntity> notifyTaskEntityList = repository.queryUnExecutedNotifyTaskList();

        Map<String, Integer> resultMap = execNotifyTask(notifyTaskEntityList);

        log.info("拼团交易-执行结算通知任务完成 待执行:{} 成功:{} 失败:{} 重试:{}",
                notifyTaskEntityList.size(), resultMap.get("successCount"),
                resultMap.get("errorCount"), resultMap.get("retryCount"));

        return resultMap;
    }

    @Override
    public Map<String, Integer> execSettlementNotifyTask(NotifyTaskEntity notifyTask) throws Exception {
        log.info("拼团交易-执行单个结算通知任务 uuid:{}", notifyTask.getUuid());
        return execNotifyTask(Collections.singletonList(notifyTask));
    }

    @Override
    public int cleanExpiredNotifyTask() {
        // 保留期截止时间：早于这个时间点的已完成任务算过期
        Date deadline = new Date(System.currentTimeMillis() - CLEAN_KEEP_DAYS * 24L * 60L * 1000L);

        // 分批删除：每批 500 行，单次任务最多删 1 万行，剩下的留给下一次任务继续删
        int total = 0;
        while (total < CLEAN_MAX_ROWS) {
            int limit = Math.min(CLEAN_BATCH_SIZE, CLEAN_MAX_ROWS - total);
            int deleted = repository.deleteExpiredNotifyTask(deadline, limit);
            if (deleted <= 0) {
                break;
            }
            total += deleted;
            // 本批没删满，说明已经没有过期数据了
            if (deleted < limit) {
                break;
            }
        }

        log.info("拼团交易-清理过期回调任务完成 保留天数:{} 清理条数:{}", CLEAN_KEEP_DAYS, total);
        return total;
    }

    /**
     * 执行回调任务并推进状态机（批量与单个共用）
     */
    private Map<String, Integer> execNotifyTask(List<NotifyTaskEntity> notifyTaskEntityList) throws Exception {
        int successCount = 0, errorCount = 0, retryCount = 0;
        for (NotifyTaskEntity notifyTask : notifyTaskEntityList) {
            // CAS 抢占：数据库裁决谁能发。抢不到说明别的通道已经在处理这条任务，本方直接跳过
            int claimCount = repository.claimNotifyTask(notifyTask);
            if (1 != claimCount) {
                log.info("拼团结算-回调任务未抢到，跳过 uuid:{}", notifyTask.getUuid());
                continue;
            }
            // 抢占成功，数据库里的 version 已 +1，同步到本地对象，回写时用它做条件
            notifyTask.setVersion((null == notifyTask.getVersion() ? 0 : notifyTask.getVersion()) + 1);

            // 回调执行：success 成功，error 失败，null 未抢到执行锁（本次不处理，退回重试态等下次任务捞取）
            String response = port.groupBuyNotify(notifyTask);

            // 按回调结果回写任务状态
            if (NotifyTaskHTTPEnumVO.SUCCESS.getCode().equals(response)) {
                int updateCount = repository.updateNotifyTaskStatusSuccess(notifyTask);
                if (1 == updateCount) {
                    successCount += 1;
                }
            } else if (NotifyTaskHTTPEnumVO.ERROR.getCode().equals(response)) {
                // 重试次数超限 → 置失败；否则置重试，等下一次任务捞取再回调
                if (null != notifyTask.getNotifyCount() && notifyTask.getNotifyCount() > MAX_RETRY_COUNT) {
                    int updateCount = repository.updateNotifyTaskStatusError(notifyTask);
                    if (1 == updateCount) {
                        errorCount += 1;
                    }
                } else {
                    int updateCount = repository.updateNotifyTaskStatusRetry(notifyTask);
                    if (1 == updateCount) {
                        retryCount += 1;
                    }
                }
            } else {
                // 没发出去（未抢到执行锁）：释放抢占，退回重试态，不消耗重试次数
                repository.releaseNotifyTask(notifyTask);
            }
        }

        Map<String, Integer> resultMap = new HashMap<>();
        resultMap.put("waitCount", notifyTaskEntityList.size());
        resultMap.put("successCount", successCount);
        resultMap.put("errorCount", errorCount);
        resultMap.put("retryCount", retryCount);

        return resultMap;
    }

}
