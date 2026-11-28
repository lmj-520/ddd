package org.example.domain.trade.repository;

import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyOrderStatisticsVO;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.TeamStockOccupyVO;
import org.example.domain.trade.model.aggregate.GroupBuyRefundAggregate;
import org.example.domain.trade.model.entity.NotifyTaskEntity;

import java.util.Date;
import java.util.List;

/**
 * 交易仓储接口
 * 领域层只声明"要什么能力"，实现在 infrastructure 层（依赖倒置）
 * 只做数据读写与 PO→VO 翻译，不含业务编排（业务编排在 domain service 层）
 */
public interface ITradeRepository {

    /**
     * 开启新团：插入 group_buy_order 记录（团维度）
     */
    void insertGroupBuyTeam(GroupBuyTeamVO groupBuyTeam);

    /**
     * 锁单占位：团内已锁人数 +1
     * 带 lock_count < target_count 条件，团满时不更新（返回影响行数 0）
     *
     * @return 影响行数，1=占位成功，0=团已满
     */
    int updateAddLockCount(String teamId);

    /**
     * 锁单回退：团内已锁人数 -1（退单释放名额）
     */
    int updateSubtractionLockCount(String teamId);

    /**
     * 结算完成：团内已完成人数 +1
     * 带 complete_count < target_count 条件
     *
     * @return 影响行数，1=更新成功，0=已达上限
     */
    int updateAddCompleteCount(String teamId);

    /**
     * 团状态置为完成（status=1）
     * 带 status=0 与 complete_count >= target_count 守卫，满员判断由数据库完成
     *
     * @return 影响行数，1=本次刚好把团顶满，0=团已满或未满
     */
    int updateTeamStatus2Complete(String teamId);

    /**
     * 团状态置为失败（status=2）
     */
    int updateTeamStatus2Fail(String teamId);

    /**
     * 按团ID查询团队信息
     */
    GroupBuyTeamVO queryGroupBuyTeamByTeamId(String teamId);

    /**
     * 按团ID查询拼团进度（目标/锁定/完成人数）
     */
    GroupBuyProgressVO queryGroupBuyProgress(String teamId);

    /**
     * 查询某活动下进行中的团（拼团中、未过期），用于前台展示可参团的小组
     *
     * @param activityId 活动ID
     * @return 团列表，按建团时间倒序
     */
    List<GroupBuyTeamVO> queryOpenTeamListByActivityId(Long activityId);

    /**
     * 查询团内已参团的人（人维度，排除已失败与已退单）
     *
     * @param teamId 拼单组队ID
     * @return 用户ID列表
     */
    List<String> queryTeamMemberUserIdList(String teamId);

    /**
     * 按外部交易单号 + 用户ID查询拼单明细
     */
    GroupBuyOrderDetailVO queryOrderDetailByOutTradeNo(String userId, String outTradeNo);

    /**
     * 写入拼单明细（人维度）
     */
    void insertGroupBuyOrderDetail(GroupBuyOrderDetailVO groupBuyOrderDetail);

    /**
     * 拼单明细状态置为完成（status=1），同时记录外部交易时间
     */
    int updateOrderStatus2Complete(String userId, String outTradeNo, Date outTradeTime);

    /**
     * 统计用户参与某活动的次数（限次校验用）
     */
    Integer queryOrderCountByActivityId(Long activityId, String userId);

    /**
     * 查询超时未支付的拼单明细（补偿任务用）
     */
    List<GroupBuyOrderDetailVO> queryTimeoutUnpaidOrderList();

    /**
     * 活动维度的拼团统计（团数、成团团数、成团人数、锁定人数）
     */
    GroupBuyOrderStatisticsVO queryOrderStatisticsByActivityId(Long activityId);

    /**
     * SC 渠道黑名单校验：命中黑名单则拦截（签约渠道下架后不记账）
     */
    boolean isSCBlackIntercept(String source, String channel);

    /**
     * 查询未执行的回调任务（notify_status 为初始 0 或重试 2），单次最多 50 条
     * <p>
     * 排序规则：先初始态 0 再重试态 2，同状态内老的优先，保证积压任务不被饿死。
     * </p>
     */
    List<NotifyTaskEntity> queryUnExecutedNotifyTaskList();

    /**
     * CAS 抢占回调任务：把任务推进到「处理中 4」并递增版本号
     * <p>
     * 判定权交给数据库：版本号与状态都匹配才更新成功（影响行数 1），
     * 抢到的一方才有资格发起回调，未抢到的一方直接跳过，不做任何状态变更。
     * </p>
     *
     * @param notifyTask 待抢占的任务（version 取当前读到的版本号）
     * @return 影响行数，1=抢占成功，0=已被他人抢走
     */
    int claimNotifyTask(NotifyTaskEntity notifyTask);

    /**
     * 回收僵死的「处理中」任务：抢占后进程崩溃，任务会一直卡在处理中 4
     * <p>
     * 把超时未回写的处理中任务退回重试态 2，由下一轮定时任务重新回调。
     * </p>
     *
     * @param deadline 僵死判定时间（update_time 早于该时间视为僵死）
     * @return 影响行数，被回收的任务条数
     */
    int reclaimTimeoutNotifyTask(Date deadline);

    /**
     * 释放抢占：执行方未真正发起回调（如未抢到执行锁）时，把任务退回重试态
     * <p>
     * 不增加回调次数——这次并没有真的发出去。
     * </p>
     *
     * @param notifyTask 已抢占的任务（version 为抢占后的版本号）
     * @return 影响行数，1=释放成功
     */
    int releaseNotifyTask(NotifyTaskEntity notifyTask);

    /**
     * 清理过期的已完成回调任务（单批删除）
     * <p>
     * 只删终态成功（notify_status=1）且更新时间早于截止时间的记录，
     * 在途任务（0初始、2重试、4处理中）与失败任务（3）一律不动。
     * </p>
     * <p>
     * 单批限量删除，避免百万行一次 DELETE 造成长事务与大量行锁。
     * </p>
     *
     * @param deadline 保留截止时间，update_time 早于该值的记录可删
     * @param limit    单批最多删除多少行
     * @return 影响行数，被删除的记录条数
     */
    int deleteExpiredNotifyTask(Date deadline, int limit);

    /**
     * 写入回调任务（本地消息表）
     * <p>
     * 与「团置完成」同事务写入，保证状态翻转与回调任务同时成功或同时失败。
     * </p>
     */
    void insertNotifyTask(NotifyTaskEntity notifyTask);

    /**
     * 查询团内已完成订单的外部交易单号列表（回调参数用）
     *
     * @param teamId 拼单组队ID
     * @return 外部交易单号列表（明细 status=1 为已完成）
     */
    List<String> queryGroupBuyCompleteOrderOutTradeNoListByTeamId(String teamId);

    /**
     * 回调任务置为完成（notify_status=1），同时回调次数 +1
     *
     * @return 影响行数，1=更新成功
     */
    int updateNotifyTaskStatusSuccess(NotifyTaskEntity notifyTask);

    /**
     * 回调任务置为失败（notify_status=3），同时回调次数 +1
     *
     * @return 影响行数，1=更新成功
     */
    int updateNotifyTaskStatusError(NotifyTaskEntity notifyTask);

    /**
     * 回调任务置为重试（notify_status=2），同时回调次数 +1
     *
     * @return 影响行数，1=更新成功
     */
    int updateNotifyTaskStatusRetry(NotifyTaskEntity notifyTask);

    /**
     * 开团：初始化团库存的 Redis 占位计数器与人数上限
     * <p>
     * 计数器初值 = 1（团主已占一个位置），与数据库 lock_count 初值严格对齐；
     * 人数上限用于老团参团时的 Redis 预筛。
     * </p>
     *
     * @param activityId  活动ID
     * @param teamId      团ID
     * @param targetCount 成团目标人数
     * @param validTime   团有效期（分钟）
     */
    void initTeamStock(Long activityId, String teamId, Integer targetCount, Integer validTime);

    /**
     * 老团参团：Redis 预筛（Lua 原子完成读上限 → 加计数 → 判满）
     * <p>
     * 整个预筛过程压缩为一次 Redis 往返，脚本在服务端原子执行。
     * Redis 不可用或读不到人数上限时返回「降级」，由数据库条件更新做最终裁决。
     * </p>
     *
     * @param activityId 活动ID
     * @param teamId     团ID
     * @return 占位凭证（含状态）
     */
    TeamStockOccupyVO occupyTeamStock(Long activityId, String teamId);

    /**
     * 退号：占位失败时把名额还回去（计数器 -1）
     * <p>
     * 与占用一一配对，保证 Redis 计数器与数据库 lock_count 长期一致。
     * </p>
     *
     * @param activityId 活动ID
     * @param teamId     团ID
     */
    void releaseTeamStock(Long activityId, String teamId);

    /**
     * 清理团库存：开团事务回滚时，团记录不存在，Redis 上的团库存也要一并清掉
     *
     * @param activityId 活动ID
     * @param teamId     团ID
     */
    void clearTeamStock(Long activityId, String teamId);

    /**
     * 退单：未支付、未成团
     * <p>
     * 明细置退单态（status=3），团锁单量 -1；同时写入退单通知任务（本地消息表）。
     * </p>
     *
     * @param groupBuyRefundAggregate 退单聚合
     * @return 退单通知任务，供退单成功后投递 MQ
     */
    NotifyTaskEntity unpaid2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate);

    /**
     * 退单：已支付、未成团
     * <p>
     * 明细置退单态（status=3），团锁单量 -1、完成量 -1；同时写入退单通知任务。
     * </p>
     *
     * @param groupBuyRefundAggregate 退单聚合
     * @return 退单通知任务，供退单成功后投递 MQ
     */
    NotifyTaskEntity paid2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate);

    /**
     * 退单：已支付、已成团
     * <p>
     * 明细置退单态（status=3），团锁单量 -1、完成量 -1，团状态按剩余人数置为
     * 「完成-含退单」或「失败」；同时写入退单通知任务。
     * </p>
     *
     * @param groupBuyRefundAggregate 退单聚合
     * @return 退单通知任务，供退单成功后投递 MQ
     */
    NotifyTaskEntity paidTeam2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate);

    /**
     * 退单恢复锁单量：把该团在 Redis 上的占用计数减一
     * <p>
     * 以订单号做幂等锁（SET NX）：同一订单只恢复一次，
     * 保证「同步恢复」与「MQ 消费补偿」两条路径叠加时不会重复退号。
     * </p>
     *
     * @param activityId 活动ID
     * @param teamId     团ID
     * @param orderId    订单ID（幂等依据）
     */
    void refund2ReleaseTeamStock(Long activityId, String teamId, String orderId);

}
