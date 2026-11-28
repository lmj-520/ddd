package org.example.infrastructure.persistent.repository;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyOrderStatisticsVO;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.TeamStockOccupyVO;
import org.example.domain.trade.model.aggregate.GroupBuyRefundAggregate;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.GroupBuyOrderEnumVO;
import org.example.domain.trade.model.valobj.NotifyTypeEnumVO;
import org.example.domain.trade.model.valobj.RefundTypeEnumVO;
import org.example.domain.trade.model.valobj.TaskNotifyCategoryEnumVO;
import org.example.domain.trade.model.valobj.TeamStockOccupyStatusEnumVO;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.dao.INotifyTaskDao;
import org.example.infrastructure.persistent.dao.IScBlackInterceptDao;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderPO;
import org.example.infrastructure.persistent.po.NotifyTaskPO;
import org.example.infrastructure.persistent.po.ScBlackInterceptPO;
import org.example.infrastructure.redis.IRedisService;
import org.example.infrastructure.redis.TeamStockLuaScript;
import org.example.infrastructure.redis.TeamStockRedisKey;
import org.example.types.common.Constants;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 交易仓储实现
 * 职责：查库拿 PO，翻译成领域对象（VO）后交给上层——PO 不出基础设施层
 * 字段搬运用 BeanUtils.copyProperties（PO/VO 同名字段自动拷贝）
 * 查询与更新全部用 MyBatis-Plus 条件构造器编码实现，不写 XML
 */
@Slf4j
@Repository
public class TradeRepository implements ITradeRepository {

    @Resource
    private IGroupBuyOrderDao groupBuyOrderDao;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Resource
    private IScBlackInterceptDao scBlackInterceptDao;

    @Resource
    private INotifyTaskDao notifyTaskDao;

    /** Redis 服务（拼团库存占位：发号器 + 分段锁 + 人数上限） */
    @Resource
    private IRedisService redisService;

    /** 成团消息目的地（MQ 回调方式下，成团时按此 destination 投递消息，格式 topic:tag） */
    @Value("${mq.topic}:${mq.tag.team-success}")
    private String topicTeamSuccessDestination;

    /** 退单消息目的地（退单成功后投递，下游据此做退款与库存恢复，格式 topic:tag） */
    @Value("${mq.topic}:${mq.tag.team-refund}")
    private String topicTeamRefundDestination;

    @Override
    public void insertGroupBuyTeam(GroupBuyTeamVO groupBuyTeam) {
        // PO → 新 PO：VO 字段与 PO 同名，直接拷贝；id / create_time / update_time 走数据库默认值
        GroupBuyOrderPO orderPO = new GroupBuyOrderPO();
        BeanUtils.copyProperties(groupBuyTeam, orderPO);
        groupBuyOrderDao.insert(orderPO);
    }

    @Override
    public int updateAddLockCount(String teamId) {
        // 原子占位：lock_count = lock_count + 1
        // 守卫一：lock_count < target_count —— 团未满才占位
        // 守卫二：valid_time > NOW() —— 团未过期才占位，防止往已过期团里继续加人头
        // 影响行数为 0 说明团已满或已过期，调用方据此判定拼团失败
        return groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .setSql("lock_count = lock_count + 1")
                .eq(GroupBuyOrderPO::getTeamId, teamId)
                .apply("lock_count < target_count")
                .apply("valid_time > NOW()"));
    }

    @Override
    public int updateSubtractionLockCount(String teamId) {
        // 原子回退：lock_count = lock_count - 1，且必须 lock_count > 0（防止减成负数）
        return groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .setSql("lock_count = lock_count - 1")
                .eq(GroupBuyOrderPO::getTeamId, teamId)
                .apply("lock_count > 0"));
    }

    @Override
    public int updateAddCompleteCount(String teamId) {
        // 原子累加：complete_count = complete_count + 1，且必须 complete_count < target_count
        return groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .setSql("complete_count = complete_count + 1")
                .eq(GroupBuyOrderPO::getTeamId, teamId)
                .apply("complete_count < target_count"));
    }

    @Override
    public int updateTeamStatus2Complete(String teamId) {
        // 团状态推进：0拼团中 → 1完成
        // 两个守卫缺一不可：
        //   status = 0                 → 团未被推进过，并发时只有一个请求能命中
        //   complete_count >= target_count → 满员与否交给数据库判断（读最新已提交值），
        //                                    不依赖 Java 层的快照值，否则并发下会集体漏判
        // 返回受影响行数：1=本次刚好把团顶满，0=团已满或未满
        return groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .set(GroupBuyOrderPO::getStatus, 1)
                .eq(GroupBuyOrderPO::getTeamId, teamId)
                .eq(GroupBuyOrderPO::getStatus, 0)
                .apply("complete_count >= target_count"));
    }

    @Override
    public int updateTeamStatus2Fail(String teamId) {
        // 团状态推进：0拼团中 → 2失败
        return groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .set(GroupBuyOrderPO::getStatus, 2)
                .eq(GroupBuyOrderPO::getTeamId, teamId)
                .eq(GroupBuyOrderPO::getStatus, 0));
    }

    @Override
    public GroupBuyTeamVO queryGroupBuyTeamByTeamId(String teamId) {
        GroupBuyOrderPO orderPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                .eq(GroupBuyOrderPO::getTeamId, teamId));
        if (null == orderPO) {
            return null;
        }
        GroupBuyTeamVO teamVO = new GroupBuyTeamVO();
        BeanUtils.copyProperties(orderPO, teamVO);
        // MQ 目的地不落团表（团表只存回调方式与地址），成团发消息时由服务端按配置注入
        if (NotifyTypeEnumVO.MQ.getCode().equals(teamVO.getNotifyType())) {
            teamVO.setNotifyMQ(topicTeamSuccessDestination);
        }
        return teamVO;
    }

    @Override
    public GroupBuyProgressVO queryGroupBuyProgress(String teamId) {
        // 只取人数与有效期相关的四列，减少无效字段传输
        GroupBuyOrderPO orderPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                .select(GroupBuyOrderPO::getTargetCount,
                        GroupBuyOrderPO::getCompleteCount,
                        GroupBuyOrderPO::getLockCount,
                        GroupBuyOrderPO::getValidTime)
                .eq(GroupBuyOrderPO::getTeamId, teamId));
        if (null == orderPO) {
            return null;
        }
        return GroupBuyProgressVO.builder()
                .targetCount(orderPO.getTargetCount())
                .completeCount(orderPO.getCompleteCount())
                .lockCount(orderPO.getLockCount())
                .validTime(orderPO.getValidTime())
                .build();
    }

    @Override
    public List<GroupBuyTeamVO> queryOpenTeamListByActivityId(Long activityId) {
        // 进行中的团：status=0（拼团中）且未过有效期；按建团时间倒序，最近的团排前面
        List<GroupBuyOrderPO> orderPOList = groupBuyOrderDao.selectList(new LambdaQueryWrapper<GroupBuyOrderPO>()
                .eq(GroupBuyOrderPO::getActivityId, activityId)
                .eq(GroupBuyOrderPO::getStatus, 0)
                .gt(GroupBuyOrderPO::getValidTime, new Date())
                .orderByDesc(GroupBuyOrderPO::getId));
        if (null == orderPOList || orderPOList.isEmpty()) {
            return Collections.emptyList();
        }
        return orderPOList.stream().map(orderPO -> {
            GroupBuyTeamVO teamVO = new GroupBuyTeamVO();
            BeanUtils.copyProperties(orderPO, teamVO);
            return teamVO;
        }).collect(Collectors.toList());
    }

    @Override
    public List<String> queryTeamMemberUserIdList(String teamId) {
        // 团内有效成员：status 0（初始/占位）与 1（已完成）都算已参团，2（失败）与 3（退单）不算
        List<GroupBuyOrderListPO> detailPOList = groupBuyOrderListDao.selectList(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .select(GroupBuyOrderListPO::getUserId)
                .eq(GroupBuyOrderListPO::getTeamId, teamId)
                .in(GroupBuyOrderListPO::getStatus, 0, 1));
        if (null == detailPOList || detailPOList.isEmpty()) {
            return Collections.emptyList();
        }
        return detailPOList.stream()
                .map(GroupBuyOrderListPO::getUserId)
                .collect(Collectors.toList());
    }

    @Override
    public GroupBuyOrderDetailVO queryOrderDetailByOutTradeNo(String userId, String outTradeNo) {
        GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .eq(GroupBuyOrderListPO::getUserId, userId)
                .eq(GroupBuyOrderListPO::getOutTradeNo, outTradeNo));
        if (null == detailPO) {
            return null;
        }
        GroupBuyOrderDetailVO detailVO = new GroupBuyOrderDetailVO();
        BeanUtils.copyProperties(detailPO, detailVO);
        return detailVO;
    }

    @Override
    public void insertGroupBuyOrderDetail(GroupBuyOrderDetailVO groupBuyOrderDetail) {
        GroupBuyOrderListPO detailPO = new GroupBuyOrderListPO();
        BeanUtils.copyProperties(groupBuyOrderDetail, detailPO);
        groupBuyOrderListDao.insert(detailPO);
    }

    @Override
    public int updateOrderStatus2Complete(String userId, String outTradeNo, Date outTradeTime) {
        // 拼单明细状态推进：0初始 → 1完成，同时记录外部交易时间
        // 带 status = 0 条件，保证幂等（重复回调不会重复更新）
        return groupBuyOrderListDao.update(null, Wrappers.<GroupBuyOrderListPO>lambdaUpdate()
                .set(GroupBuyOrderListPO::getStatus, 1)
                .set(GroupBuyOrderListPO::getOutTradeTime, outTradeTime)
                .eq(GroupBuyOrderListPO::getUserId, userId)
                .eq(GroupBuyOrderListPO::getOutTradeNo, outTradeNo)
                .eq(GroupBuyOrderListPO::getStatus, 0));
    }

    @Override
    public Integer queryOrderCountByActivityId(Long activityId, String userId) {
        // 限次校验：统计用户在该活动下的拼单总次数（含未支付、已退单的）
        Long count = groupBuyOrderListDao.selectCount(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .eq(GroupBuyOrderListPO::getActivityId, activityId)
                .eq(GroupBuyOrderListPO::getUserId, userId));
        return null == count ? 0 : count.intValue();
    }

    @Override
    public List<GroupBuyOrderDetailVO> queryTimeoutUnpaidOrderList() {
        // 超时未支付：status=0 初始态 且 out_trade_time 为空 且 已过有效期（end_time < 当前时间）
        List<GroupBuyOrderListPO> detailPOList = groupBuyOrderListDao.selectList(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .eq(GroupBuyOrderListPO::getStatus, 0)
                .isNull(GroupBuyOrderListPO::getOutTradeTime)
                .lt(GroupBuyOrderListPO::getEndTime, new Date())
                .last("limit 10"));
        if (null == detailPOList || detailPOList.isEmpty()) {
            return Collections.emptyList();
        }
        return detailPOList.stream().map(detailPO -> {
            GroupBuyOrderDetailVO detailVO = new GroupBuyOrderDetailVO();
            BeanUtils.copyProperties(detailPO, detailVO);
            return detailVO;
        }).collect(Collectors.toList());
    }

    @Override
    public GroupBuyOrderStatisticsVO queryOrderStatisticsByActivityId(Long activityId) {
        // 活动维度聚合：一次查询拿到团数、成团团数、成团人数、锁定人数
        // 这里用 QueryWrapper（字符串列名）而非 LambdaQueryWrapper，聚合函数无法用 SFunction 表达
        List<Map<String, Object>> maps = groupBuyOrderDao.selectMaps(new QueryWrapper<GroupBuyOrderPO>()
                .select("count(*) as team_count",
                        "sum(case when status = 1 then 1 else 0 end) as success_team_count",
                        "sum(complete_count) as complete_user_count",
                        "sum(lock_count) as lock_user_count")
                .eq("activity_id", activityId));
        if (null == maps || maps.isEmpty()) {
            return GroupBuyOrderStatisticsVO.builder()
                    .activityId(activityId)
                    .teamCount(0)
                    .successTeamCount(0)
                    .completeUserCount(0)
                    .lockUserCount(0)
                    .build();
        }
        Map<String, Object> row = maps.get(0);
        return GroupBuyOrderStatisticsVO.builder()
                .activityId(activityId)
                .teamCount(intValue(row.get("team_count")))
                .successTeamCount(intValue(row.get("success_team_count")))
                .completeUserCount(intValue(row.get("complete_user_count")))
                .lockUserCount(intValue(row.get("lock_user_count")))
                .build();
    }

    /**
     * 聚合结果的数值转换：SUM 在无数据时为 NULL，COUNT 为 Long
     */
    private Integer intValue(Object value) {
        if (null == value) {
            return 0;
        }
        return ((Number) value).intValue();
    }

    @Override
    public boolean isSCBlackIntercept(String source, String channel) {
        // 渠道黑名单：source + channel 命中即拦截（签约渠道下架后不记账）
        Long count = scBlackInterceptDao.selectCount(Wrappers.<ScBlackInterceptPO>lambdaQuery()
                .eq(ScBlackInterceptPO::getSource, source)
                .eq(ScBlackInterceptPO::getChannel, channel));
        return null != count && count > 0;
    }

    @Override
    public List<NotifyTaskEntity> queryUnExecutedNotifyTaskList() {
        // 未执行的回调任务：初始态 0 与重试态 2 都需要再跑一次，单次限量 50 条防止一次跑太多
        // 排序：初始态 0 优先于重试态 2，同状态内老的优先，同时间按 id 兜底保证顺序稳定
        // 配合索引 idx_status_create(notify_status, create_time, id) 使用，MySQL 可直接走索引免去 filesort
        List<NotifyTaskPO> notifyTaskPOList = notifyTaskDao.selectList(new LambdaQueryWrapper<NotifyTaskPO>()
                .in(NotifyTaskPO::getNotifyStatus, 0, 2)
                .orderByAsc(NotifyTaskPO::getNotifyStatus)
                .orderByAsc(NotifyTaskPO::getCreateTime)
                .orderByAsc(NotifyTaskPO::getId)
                .last("limit 50"));
        if (null == notifyTaskPOList || notifyTaskPOList.isEmpty()) {
            return Collections.emptyList();
        }
        return notifyTaskPOList.stream().map(notifyTaskPO -> {
            NotifyTaskEntity notifyTaskEntity = new NotifyTaskEntity();
            BeanUtils.copyProperties(notifyTaskPO, notifyTaskEntity);
            return notifyTaskEntity;
        }).collect(Collectors.toList());
    }

    @Override
    public int claimNotifyTask(NotifyTaskEntity notifyTask) {
        // CAS 抢占：把任务推进到「处理中 4」并把 version +1
        // 三个条件缺一不可：
        //   version = 读到的版本      → 只有读到同一版本的一方能抢到（并发时只有一方成功）
        //   notify_status IN (0, 2)   → 已完成/失败/已被抢走的任务不再重复抢
        // 影响行数 = 1 表示抢到，= 0 表示被别人抢走了，本方直接跳过不发送
        Integer version = null == notifyTask.getVersion() ? 0 : notifyTask.getVersion();
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 4)
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getUuid, notifyTask.getUuid())
                .eq(NotifyTaskPO::getVersion, version)
                .in(NotifyTaskPO::getNotifyStatus, 0, 2));
    }

    @Override
    public int reclaimTimeoutNotifyTask(Date deadline) {
        // 回收僵死任务：抢占成功但进程崩溃/被杀，任务会永远卡在「处理中 4」
        // 把超时未回写的退回「重试 2」，由下一轮定时任务重新回调
        // version +1 是为了作废原执行方手里那个版本号，让它迟到的回写更新不到行
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 2)
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getNotifyStatus, 4)
                .lt(NotifyTaskPO::getUpdateTime, deadline));
    }

    @Override
    public int releaseNotifyTask(NotifyTaskEntity notifyTask) {
        // 释放抢占：本次没有真正发出去（没拿到执行锁），退回「重试 2」等下一轮
        // 不加 notify_count —— 这次并没有真的发出去，不该消耗重试额度
        Integer version = null == notifyTask.getVersion() ? 0 : notifyTask.getVersion();
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 2)
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getUuid, notifyTask.getUuid())
                .eq(NotifyTaskPO::getVersion, version)
                .eq(NotifyTaskPO::getNotifyStatus, 4));
    }

    @Override
    public int deleteExpiredNotifyTask(Date deadline, int limit) {
        // 只清理终态成功（status=1）且更新时间早于截止时间的记录
        // 在途任务（0初始、2重试、4处理中）与失败任务（3）都不在清理范围内
        // 先查一批主键再按主键删除：DELETE ... LIMIT 在 MySQL 中不能带 ORDER BY，
        // 用「查 id + 批量删」两步走还能顺带利用 idx_status_update(notify_status, update_time)
        List<NotifyTaskPO> expiredPOList = notifyTaskDao.selectList(new LambdaQueryWrapper<NotifyTaskPO>()
                .select(NotifyTaskPO::getId)
                .eq(NotifyTaskPO::getNotifyStatus, 1)
                .lt(NotifyTaskPO::getUpdateTime, deadline)
                .orderByAsc(NotifyTaskPO::getUpdateTime)
                .orderByAsc(NotifyTaskPO::getId)
                .last("limit " + limit));
        if (null == expiredPOList || expiredPOList.isEmpty()) {
            return 0;
        }
        List<Long> expiredIdList = expiredPOList.stream().map(NotifyTaskPO::getId).collect(Collectors.toList());
        // 删除时再带一遍状态与时间条件，避免查出到删除之间状态被改动的记录被误删
        return notifyTaskDao.delete(new LambdaQueryWrapper<NotifyTaskPO>()
                .in(NotifyTaskPO::getId, expiredIdList)
                .eq(NotifyTaskPO::getNotifyStatus, 1)
                .lt(NotifyTaskPO::getUpdateTime, deadline));
    }

    @Override
    public void insertNotifyTask(NotifyTaskEntity notifyTask) {
        NotifyTaskPO notifyTaskPO = new NotifyTaskPO();
        BeanUtils.copyProperties(notifyTask, notifyTaskPO);
        notifyTaskDao.insert(notifyTaskPO);
    }

    @Override
    public List<String> queryGroupBuyCompleteOrderOutTradeNoListByTeamId(String teamId) {
        // 团内已完成的拼单明细（status=1），取其外部交易单号作为回调参数
        List<GroupBuyOrderListPO> detailPOList = groupBuyOrderListDao.selectList(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .select(GroupBuyOrderListPO::getOutTradeNo)
                .eq(GroupBuyOrderListPO::getTeamId, teamId)
                .eq(GroupBuyOrderListPO::getStatus, 1));
        if (null == detailPOList || detailPOList.isEmpty()) {
            return Collections.emptyList();
        }
        return detailPOList.stream()
                .map(GroupBuyOrderListPO::getOutTradeNo)
                .collect(Collectors.toList());
    }

    @Override
    public int updateNotifyTaskStatusSuccess(NotifyTaskEntity notifyTask) {
        // 回调成功：状态置 1 完成，回调次数 +1
        // 条件：uuid + version（抢占后的版本）+ 处理中 4
        // 只有成功抢到任务且版本号未被作废的一方才能回写，迟到的回写更新不到行
        Integer version = null == notifyTask.getVersion() ? 0 : notifyTask.getVersion();
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 1)
                .setSql("notify_count = notify_count + 1")
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getUuid, notifyTask.getUuid())
                .eq(NotifyTaskPO::getVersion, version)
                .eq(NotifyTaskPO::getNotifyStatus, 4));
    }

    @Override
    public int updateNotifyTaskStatusError(NotifyTaskEntity notifyTask) {
        // 回调失败且重试超限：状态置 3 失败，回调次数 +1
        Integer version = null == notifyTask.getVersion() ? 0 : notifyTask.getVersion();
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 3)
                .setSql("notify_count = notify_count + 1")
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getUuid, notifyTask.getUuid())
                .eq(NotifyTaskPO::getVersion, version)
                .eq(NotifyTaskPO::getNotifyStatus, 4));
    }

    @Override
    public void initTeamStock(Long activityId, String teamId, Integer targetCount, Integer validTime) {
        if (null == activityId || null == teamId || null == targetCount) {
            return;
        }
        try {
            // 一次往返完成两个 key 的初始化：占用计数初值 1（团主已占）+ 人数上限
            // 人数上限用 Redis 原生 SET 写入（纯数字文本），Lua 侧可直接 tonumber 解析
            // TTL = 团有效期 + 60 分钟，兜底过期团
            long ttlSeconds = (null != validTime ? validTime.longValue() : 0L) * 60L + 3600L;
            redisService.eval(TeamStockLuaScript.INIT, List.of(
                    TeamStockRedisKey.cntKey(activityId, teamId),
                    TeamStockRedisKey.targetKey(activityId, teamId)),
                    1, (int) ttlSeconds, targetCount);
        } catch (Exception e) {
            // Redis 是优化层，写不进去不影响开团；后续参团走降级，由数据库条件更新裁决
            log.warn("开团-初始化Redis团库存失败 activityId:{} teamId:{}", activityId, teamId, e);
        }
    }

    @Override
    public TeamStockOccupyVO occupyTeamStock(Long activityId, String teamId) {
        if (null == activityId || null == teamId) {
            return TeamStockOccupyVO.builder()
                    .activityId(activityId).teamId(teamId)
                    .status(TeamStockOccupyStatusEnumVO.DEGRADED).build();
        }
        try {
            // 一次往返完成「读上限 → 加计数 → 判满 → 必要时退号」，服务端原子执行
            Object result = redisService.eval(TeamStockLuaScript.OCCUPY, List.of(
                    TeamStockRedisKey.cntKey(activityId, teamId),
                    TeamStockRedisKey.targetKey(activityId, teamId)));
            int code = TeamStockLuaScript.resultCode(result, TeamStockLuaScript.CODE_DEGRADED);
            if (TeamStockLuaScript.CODE_FULL == code) {
                return TeamStockOccupyVO.builder()
                        .activityId(activityId).teamId(teamId)
                        .status(TeamStockOccupyStatusEnumVO.FULL).build();
            }
            if (TeamStockLuaScript.CODE_OCCUPIED == code) {
                return TeamStockOccupyVO.builder()
                        .activityId(activityId).teamId(teamId)
                        .status(TeamStockOccupyStatusEnumVO.OCCUPIED).build();
            }
            // 上限读不到（Redis 重启 / 未初始化 / 计数器已过期）：降级，交给数据库条件更新裁决
            return TeamStockOccupyVO.builder()
                    .activityId(activityId).teamId(teamId)
                    .status(TeamStockOccupyStatusEnumVO.DEGRADED).build();
        } catch (Exception e) {
            // Redis 异常：脚本整体原子，失败时不会有半截状态，直接降级走数据库
            log.warn("参团-Redis占位异常，降级走数据库 activityId:{} teamId:{}", activityId, teamId, e);
            return TeamStockOccupyVO.builder()
                    .activityId(activityId).teamId(teamId)
                    .status(TeamStockOccupyStatusEnumVO.DEGRADED).build();
        }
    }

    @Override
    public void releaseTeamStock(Long activityId, String teamId) {
        if (null == activityId || null == teamId) {
            return;
        }
        try {
            // 一次往返完成「存在性判断 + 计数 -1」，与占用一一配对
            redisService.eval(TeamStockLuaScript.RELEASE, List.of(
                    TeamStockRedisKey.cntKey(activityId, teamId)));
        } catch (Exception e) {
            log.warn("参团-Redis释放库存失败 activityId:{} teamId:{}", activityId, teamId, e);
        }
    }

    @Override
    public void clearTeamStock(Long activityId, String teamId) {
        if (null == activityId || null == teamId) {
            return;
        }
        try {
            redisService.remove(TeamStockRedisKey.cntKey(activityId, teamId));
            redisService.remove(TeamStockRedisKey.targetKey(activityId, teamId));
        } catch (Exception e) {
            log.warn("开团-清理Redis团库存失败 activityId:{} teamId:{}", activityId, teamId, e);
        }
    }

    @Override
    public int updateNotifyTaskStatusRetry(NotifyTaskEntity notifyTask) {
        // 回调失败但还能重试：状态置 2 重试，回调次数 +1，等下一次任务捞取再跑
        Integer version = null == notifyTask.getVersion() ? 0 : notifyTask.getVersion();
        return notifyTaskDao.update(null, Wrappers.<NotifyTaskPO>lambdaUpdate()
                .set(NotifyTaskPO::getNotifyStatus, 2)
                .setSql("notify_count = notify_count + 1")
                .setSql("version = version + 1")
                .eq(NotifyTaskPO::getUuid, notifyTask.getUuid())
                .eq(NotifyTaskPO::getVersion, version)
                .eq(NotifyTaskPO::getNotifyStatus, 4));
    }

    @Override
    @Transactional(timeout = 5000, rollbackFor = Exception.class)
    public NotifyTaskEntity unpaid2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate) {
        TradeRefundOrderEntity refundOrder = groupBuyRefundAggregate.getTradeRefundOrderEntity();
        GroupBuyProgressVO progress = groupBuyRefundAggregate.getGroupBuyProgress();

        // 明细置退单态（status=3）：带 status=0 守卫，只退「未支付」的订单
        int detailRows = groupBuyOrderListDao.update(null, Wrappers.<GroupBuyOrderListPO>lambdaUpdate()
                .set(GroupBuyOrderListPO::getStatus, 3)
                .eq(GroupBuyOrderListPO::getUserId, refundOrder.getUserId())
                .eq(GroupBuyOrderListPO::getOrderId, refundOrder.getOrderId())
                .eq(GroupBuyOrderListPO::getStatus, 0));
        if (1 != detailRows) {
            log.error("退单-未支付未成团，更新订单状态(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        // 团锁单量回退：带 status=0 守卫，只退还在拼团中的团
        int teamRows = groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .setSql("lock_count = lock_count + " + delta(progress.getLockCount()))
                .eq(GroupBuyOrderPO::getTeamId, refundOrder.getTeamId())
                .eq(GroupBuyOrderPO::getStatus, 0));
        if (1 != teamRows) {
            log.error("退单-未支付未成团，更新组队记录(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        // 本地消息表：退单消息与退单落库同事务写入，保证消息一定会被投出去
        return insertRefundNotifyTask(refundOrder, RefundTypeEnumVO.UNPAID_UNLOCK,
                TaskNotifyCategoryEnumVO.TRADE_UNPAID2REFUND);
    }

    @Override
    @Transactional(timeout = 5000, rollbackFor = Exception.class)
    public NotifyTaskEntity paid2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate) {
        TradeRefundOrderEntity refundOrder = groupBuyRefundAggregate.getTradeRefundOrderEntity();
        GroupBuyProgressVO progress = groupBuyRefundAggregate.getGroupBuyProgress();

        // 明细置退单态（status=3）：带 status=1 守卫，只退「已支付」的订单
        int detailRows = groupBuyOrderListDao.update(null, Wrappers.<GroupBuyOrderListPO>lambdaUpdate()
                .set(GroupBuyOrderListPO::getStatus, 3)
                .eq(GroupBuyOrderListPO::getUserId, refundOrder.getUserId())
                .eq(GroupBuyOrderListPO::getOrderId, refundOrder.getOrderId())
                .eq(GroupBuyOrderListPO::getStatus, 1));
        if (1 != detailRows) {
            log.error("退单-已支付未成团，更新订单状态(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        // 团锁单量与完成量一起回退：带 status=0 守卫
        int teamRows = groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                .setSql("lock_count = lock_count + " + delta(progress.getLockCount()))
                .setSql("complete_count = complete_count + " + delta(progress.getCompleteCount()))
                .eq(GroupBuyOrderPO::getTeamId, refundOrder.getTeamId())
                .eq(GroupBuyOrderPO::getStatus, 0));
        if (1 != teamRows) {
            log.error("退单-已支付未成团，更新组队记录(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        return insertRefundNotifyTask(refundOrder, RefundTypeEnumVO.PAID_UNFORMED,
                TaskNotifyCategoryEnumVO.TRADE_PAID2REFUND);
    }

    @Override
    @Transactional(timeout = 5000, rollbackFor = Exception.class)
    public NotifyTaskEntity paidTeam2Refund(GroupBuyRefundAggregate groupBuyRefundAggregate) {
        TradeRefundOrderEntity refundOrder = groupBuyRefundAggregate.getTradeRefundOrderEntity();
        GroupBuyProgressVO progress = groupBuyRefundAggregate.getGroupBuyProgress();
        GroupBuyOrderEnumVO teamStatus = groupBuyRefundAggregate.getGroupBuyOrderEnumVO();

        // 明细置退单态（status=3）：带 status=1 守卫，只退「已支付」的订单
        int detailRows = groupBuyOrderListDao.update(null, Wrappers.<GroupBuyOrderListPO>lambdaUpdate()
                .set(GroupBuyOrderListPO::getStatus, 3)
                .eq(GroupBuyOrderListPO::getUserId, refundOrder.getUserId())
                .eq(GroupBuyOrderListPO::getOrderId, refundOrder.getOrderId())
                .eq(GroupBuyOrderListPO::getStatus, 1));
        if (1 != detailRows) {
            log.error("退单-已支付已成团，更新订单状态(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        // 团计数回退 + 团状态推进：
        //   还剩其他人 → status=3 完成含退单（守卫 complete_count > 1）
        //   全退了     → status=2 失败（守卫 complete_count = 1）
        int teamRows;
        if (GroupBuyOrderEnumVO.FAIL.equals(teamStatus)) {
            teamRows = groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                    .setSql("lock_count = lock_count + " + delta(progress.getLockCount()))
                    .setSql("complete_count = complete_count + " + delta(progress.getCompleteCount()))
                    .set(GroupBuyOrderPO::getStatus, 2)
                    .eq(GroupBuyOrderPO::getTeamId, refundOrder.getTeamId())
                    .in(GroupBuyOrderPO::getStatus, 1, 3)
                    .apply("complete_count = 1"));
        } else {
            teamRows = groupBuyOrderDao.update(null, Wrappers.<GroupBuyOrderPO>lambdaUpdate()
                    .setSql("lock_count = lock_count + " + delta(progress.getLockCount()))
                    .setSql("complete_count = complete_count + " + delta(progress.getCompleteCount()))
                    .set(GroupBuyOrderPO::getStatus, 3)
                    .eq(GroupBuyOrderPO::getTeamId, refundOrder.getTeamId())
                    .in(GroupBuyOrderPO::getStatus, 1, 3)
                    .apply("complete_count > 1"));
        }
        if (1 != teamRows) {
            log.error("退单-已支付已成团，更新组队记录(退单)失败 userId:{} orderId:{}",
                    refundOrder.getUserId(), refundOrder.getOrderId());
            throw new AppException(ResponseCode.UPDATE_ZERO.getCode(), ResponseCode.UPDATE_ZERO.getInfo());
        }

        return insertRefundNotifyTask(refundOrder, RefundTypeEnumVO.PAID_FORMED,
                TaskNotifyCategoryEnumVO.TRADE_PAID_TEAM2REFUND);
    }

    @Override
    public void refund2ReleaseTeamStock(Long activityId, String teamId, String orderId) {
        if (null == activityId || null == teamId || null == orderId) {
            return;
        }
        // 幂等锁：以订单号做键，同一订单只恢复一次锁单量。
        // 同步恢复与 MQ 消费补偿两条路径叠加时，靠这把锁避免重复退号。
        String lockKey = "refund_lock_" + orderId;
        Boolean lockAcquired = redisService.setNx(lockKey, 30, TimeUnit.DAYS);
        if (!Boolean.TRUE.equals(lockAcquired)) {
            log.warn("退单-恢复锁单量已执行过，跳过 orderId:{} teamId:{}", orderId, teamId);
            return;
        }
        try {
            releaseTeamStock(activityId, teamId);
            log.info("退单-恢复锁单量成功 orderId:{} activityId:{} teamId:{}", orderId, activityId, teamId);
        } catch (Exception e) {
            // 恢复失败要释放锁，允许 MQ 重新消费再试一次
            redisService.remove(lockKey);
            throw e;
        }
    }

    /**
     * 写入退单通知任务（本地消息表）
     * <p>
     * 与退单落库同事务写入：退单成功就一定有消息，消息丢了由定时任务补偿。
     * </p>
     */
    private NotifyTaskEntity insertRefundNotifyTask(TradeRefundOrderEntity refundOrder,
                                                    RefundTypeEnumVO refundType,
                                                    TaskNotifyCategoryEnumVO category) {
        Map<String, Object> parameter = new HashMap<>();
        parameter.put("type", refundType.getCode());
        parameter.put("userId", refundOrder.getUserId());
        parameter.put("teamId", refundOrder.getTeamId());
        parameter.put("orderId", refundOrder.getOrderId());
        parameter.put("outTradeNo", refundOrder.getOutTradeNo());
        parameter.put("activityId", refundOrder.getActivityId());

        String uuid = refundOrder.getTeamId() + Constants.UNDERLINE + category.getCode()
                + Constants.UNDERLINE + refundOrder.getOrderId();

        NotifyTaskPO notifyTaskPO = new NotifyTaskPO();
        notifyTaskPO.setActivityId(refundOrder.getActivityId());
        notifyTaskPO.setTeamId(refundOrder.getTeamId());
        notifyTaskPO.setNotifyCategory(category.getCode());
        notifyTaskPO.setNotifyType(NotifyTypeEnumVO.MQ.getCode());
        notifyTaskPO.setNotifyMQ(topicTeamRefundDestination);
        notifyTaskPO.setNotifyCount(0);
        notifyTaskPO.setNotifyStatus(0);
        notifyTaskPO.setVersion(0);
        notifyTaskPO.setParameterJson(JSON.toJSONString(parameter));
        notifyTaskPO.setUuid(uuid);
        notifyTaskDao.insert(notifyTaskPO);

        return NotifyTaskEntity.builder()
                .activityId(refundOrder.getActivityId())
                .teamId(refundOrder.getTeamId())
                .notifyCategory(category.getCode())
                .notifyType(NotifyTypeEnumVO.MQ.getCode())
                .notifyMQ(topicTeamRefundDestination)
                .notifyCount(0)
                .notifyStatus(0)
                .version(0)
                .parameterJson(notifyTaskPO.getParameterJson())
                .uuid(uuid)
                .build();
    }

    /**
     * 计数增量转 SQL 片段：只允许整数，杜绝拼接注入
     */
    private String delta(Integer value) {
        return null == value ? "0" : String.valueOf(value.intValue());
    }

}
