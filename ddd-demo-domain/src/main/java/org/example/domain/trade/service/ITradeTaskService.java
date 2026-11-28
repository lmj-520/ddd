package org.example.domain.trade.service;

import org.example.domain.trade.model.entity.NotifyTaskEntity;

import java.util.Map;

/**
 * 拼团交易任务服务接口
 * <p>
 * 负责成团回调通知任务的执行与状态回写（回调任务表 notify_task 的状态机推进）。
 * </p>
 */
public interface ITradeTaskService {

    /**
     * 执行结算通知任务（成团回调）
     * <p>
     * 捞取未执行的回调任务逐个回调，并按回调结果回写任务状态。
     * </p>
     *
     * @return 执行统计：waitCount 待执行数、successCount 成功数、errorCount 失败数、retryCount 重试数
     */
    Map<String, Integer> execSettlementNotifyJob() throws Exception;

    /**
     * 执行单个结算通知任务（成团回调）
     * <p>
     * 结算成功后立即调用，无需等定时任务捞取，把回调时延从小时级压到毫秒级。
     * </p>
     *
     * @param notifyTask 回调任务
     * @return 执行统计：waitCount 待执行数、successCount 成功数、errorCount 失败数、retryCount 重试数
     */
    Map<String, Integer> execSettlementNotifyTask(NotifyTaskEntity notifyTask) throws Exception;

    /**
     * 清理过期的回调任务记录
     * <p>
     * notify_task 是只增不减的本地消息表，成功与失败的记录会一直堆积。
     * 本方法只清理「已完成（notify_status=1）」且更新时间超过保留期的记录，
     * 在途任务（0初始、2重试、4处理中）与失败任务（3）一律不动。
     * </p>
     * <p>
     * 删除按批次进行，避免单次删除大量数据造成长事务与大量行锁。
     * </p>
     *
     * @return 被清理的记录条数
     */
    int cleanExpiredNotifyTask();

}
