package org.example.test;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.MarketPayOrderEntity;
import org.example.domain.trade.model.valobj.TradeOrderStatusEnumVO;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.infrastructure.cache.ActivityConfigCache;
import org.example.infrastructure.persistent.dao.IGroupBuyActivityDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.po.GroupBuyActivityPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderPO;
import org.example.types.exception.AppException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 拼团锁单业务测试
 * 覆盖：新团锁单 / 老团加入 / 团满拦截 / 限次拦截 / 人群拦截 / 活动不可用
 */
@Slf4j
@SpringBootTest
public class TradeLockOrderTest {

    private static final Long ACTIVITY_ID = 100123L;

    private static final String USER_ID = "lockuser01";

    private static final String GOODS_ID = "9890001";

    private static final String SOURCE = "s01";

    private static final String CHANNEL = "c01";

    @Resource
    private ITradeLockOrderService tradeLockOrderService;

    @Resource
    private IGroupBuyOrderDao groupBuyOrderDao;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Resource
    private IGroupBuyActivityDao groupBuyActivityDao;

    @Resource
    private ActivityConfigCache activityConfigCache;

    /**
     * 活动配置有缓存，改完配置必须失效，否则用例读到的是旧配置
     */
    @BeforeEach
    public void evictActivityConfigCache() {
        activityConfigCache.evict(ACTIVITY_ID);
    }

    /**
     * 场景一：新团锁单成功 —— 落 1 条团记录 + 1 条明细记录
     */
    @Test
    public void test_lockMarketPayOrder_newTeam() throws Exception {
        GroupBuyTeamVO team = buildTeam(null);
        GroupBuyOrderDetailVO detail = buildDetail();
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(team, detail,
                    buildTrialBalance(true));
            teamId = order.getTeamId();

            Assertions.assertNotNull(order, "锁单结果不应为null");
            Assertions.assertNotNull(order.getTeamId(), "团号不应为null");
            Assertions.assertEquals(8, order.getTeamId().length(), "团号应为8位");
            Assertions.assertNotNull(order.getOrderId(), "订单号不应为null");
            Assertions.assertEquals(12, order.getOrderId().length(), "订单号应为12位");
            Assertions.assertEquals(TradeOrderStatusEnumVO.CREATE, order.getTradeOrderStatusEnumVO());
            Assertions.assertEquals(0, new BigDecimal("90.00").compareTo(order.getPayPrice()));

            // 团记录：目标人数取活动配置(3)，锁定1，完成0，状态拼团中
            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, order.getTeamId()));
            Assertions.assertNotNull(teamPO, "团记录应落库");
            Assertions.assertEquals(3, teamPO.getTargetCount(), "成团目标人数应取活动配置");
            Assertions.assertEquals(1, teamPO.getLockCount(), "新团锁定人数应为1");
            Assertions.assertEquals(0, teamPO.getCompleteCount(), "新团完成人数应为0");
            Assertions.assertEquals(0, teamPO.getStatus(), "新团状态应为拼团中");
            Assertions.assertNotNull(teamPO.getStartTime());
            Assertions.assertNotNull(teamPO.getEndTime());
            Assertions.assertNotNull(teamPO.getValidTime(), "团有效截止时间不应为null");

            // 明细记录：初始状态 + bizId 防重格式
            GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getOrderId, order.getOrderId()));
            Assertions.assertNotNull(detailPO, "拼单明细应落库");
            Assertions.assertEquals(0, detailPO.getStatus(), "明细状态应为初始");
            Assertions.assertEquals(ACTIVITY_ID + "_" + USER_ID + "_1", detailPO.getBizId(), "bizId应为活动_用户_次数");
            Assertions.assertEquals(order.getTeamId(), detailPO.getTeamId());
            Assertions.assertNotNull(detailPO.getEndTime(), "明细支付截止时间不应为null");

            log.info("新团锁单成功 teamId:{} orderId:{} bizId:{}", order.getTeamId(), order.getOrderId(),
                    detailPO.getBizId());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景二：老团加入 —— 团锁定人数 +1，不新增团记录
     */
    @Test
    public void test_lockMarketPayOrder_joinTeam() throws Exception {
        GroupBuyTeamVO newTeam = buildTeam(null);
        GroupBuyOrderDetailVO newDetail = buildDetail();
        String teamId = null;
        try {
            MarketPayOrderEntity first = tradeLockOrderService.lockMarketPayOrder(newTeam, newDetail,
                    buildTrialBalance(true));
            teamId = first.getTeamId();

            // 第二个用户加入同一个团
            GroupBuyTeamVO joinTeam = buildTeam(teamId);
            GroupBuyOrderDetailVO joinDetail = buildDetail();
            joinDetail.setUserId("lockuser02");

            MarketPayOrderEntity second = tradeLockOrderService.lockMarketPayOrder(joinTeam, joinDetail,
                    buildTrialBalance(true));
            Assertions.assertEquals(teamId, second.getTeamId(), "加入已有团应返回同一个团号");

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(2, teamPO.getLockCount(), "老团加入后锁定人数应为2");

            Long detailCount = groupBuyOrderListDao.selectCount(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getTeamId, teamId));
            Assertions.assertEquals(2L, detailCount, "团内应有2条明细");

            log.info("老团加入成功 teamId:{} lockCount:{}", teamId, teamPO.getLockCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景三：团满拦截 —— 锁定人数已达目标人数，抛 E0006
     */
    @Test
    public void test_lockMarketPayOrder_teamFull() throws Exception {
        GroupBuyTeamVO newTeam = buildTeam(null);
        GroupBuyOrderDetailVO newDetail = buildDetail();
        String teamId = null;
        try {
            MarketPayOrderEntity first = tradeLockOrderService.lockMarketPayOrder(newTeam, newDetail,
                    buildTrialBalance(true));
            teamId = first.getTeamId();

            // 直接把锁定人数改到目标人数(3)，模拟团已满
            groupBuyOrderDao.update(null, new LambdaUpdateWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId)
                    .set(GroupBuyOrderPO::getLockCount, 3));

            GroupBuyTeamVO joinTeam = buildTeam(teamId);
            GroupBuyOrderDetailVO joinDetail = buildDetail();
            joinDetail.setUserId("lockuser02");

            AppException exception = Assertions.assertThrows(AppException.class,
                    () -> tradeLockOrderService.lockMarketPayOrder(joinTeam, joinDetail, buildTrialBalance(true)));
            Assertions.assertEquals("E0006", exception.getCode(), "团满应抛E0006");
            log.info("团满拦截生效，错误码：{}", exception.getCode());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景四：限次拦截 —— 用户参与次数已达上限(1)，抛 E0103
     */
    @Test
    public void test_lockMarketPayOrder_takeLimit() throws Exception {
        GroupBuyTeamVO newTeam = buildTeam(null);
        GroupBuyOrderDetailVO newDetail = buildDetail();
        String teamId = null;
        try {
            MarketPayOrderEntity first = tradeLockOrderService.lockMarketPayOrder(newTeam, newDetail,
                    buildTrialBalance(true));
            teamId = first.getTeamId();

            // 同一用户再次锁单，活动 take_limit_count=1，应被限次拦截
            GroupBuyTeamVO againTeam = buildTeam(null);
            GroupBuyOrderDetailVO againDetail = buildDetail();

            AppException exception = Assertions.assertThrows(AppException.class,
                    () -> tradeLockOrderService.lockMarketPayOrder(againTeam, againDetail, buildTrialBalance(true)));
            Assertions.assertEquals("E0103", exception.getCode(), "超限次应抛E0103");
            log.info("限次拦截生效，错误码：{}", exception.getCode());
        } finally {
            clean(teamId);
            cleanUserDetails();
        }
    }

    /**
     * 场景五：人群拦截 —— 试算阶段判定该用户不在活动人群内时，锁单抛 E0007
     */
    @Test
    public void test_lockMarketPayOrder_crowdLimit() throws Exception {
        // 临时把活动改成限定人群
        groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                .set(GroupBuyActivityPO::getTagScope, 1)
                .set(GroupBuyActivityPO::getTagId, "tag001"));
        activityConfigCache.evict(ACTIVITY_ID);
        String teamId = null;
        try {
            // 未命中人群：试算结果里的 isEnable=false 即人群未命中的结论
            GroupBuyTeamVO missTeam = buildTeam(null);
            GroupBuyOrderDetailVO missDetail = buildDetail();
            missDetail.setUserId("lockuser_not_in_crowd");

            AppException exception = Assertions.assertThrows(AppException.class,
                    () -> tradeLockOrderService.lockMarketPayOrder(missTeam, missDetail, buildTrialBalance(false)));
            Assertions.assertEquals("E0007", exception.getCode(), "未命中人群应抛E0007");
            log.info("人群拦截生效，错误码：{}", exception.getCode());
        } finally {
            // 还原活动配置
            groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                    .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                    .set(GroupBuyActivityPO::getTagScope, 0)
                    .set(GroupBuyActivityPO::getTagId, "tag001"));
            activityConfigCache.evict(ACTIVITY_ID);
            clean(teamId);
        }
    }

    /**
     * 场景六：活动不可用 —— 活动不存在(E0002) / 活动未生效(E0101) / 不在有效时间内(E0102)
     */
    @Test
    public void test_lockMarketPayOrder_activityUnavailable() {
        // 活动不存在
        GroupBuyTeamVO notExistTeam = buildTeam(null);
        notExistTeam.setActivityId(999999L);
        GroupBuyOrderDetailVO notExistDetail = buildDetail();
        AppException notExistException = Assertions.assertThrows(AppException.class,
                () -> tradeLockOrderService.lockMarketPayOrder(notExistTeam, notExistDetail, buildTrialBalance(true)));
        Assertions.assertEquals("E0002", notExistException.getCode(), "活动不存在应抛E0002");

        // 活动未生效
        groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                .set(GroupBuyActivityPO::getStatus, 2));
        activityConfigCache.evict(ACTIVITY_ID);
        try {
            GroupBuyTeamVO disabledTeam = buildTeam(null);
            GroupBuyOrderDetailVO disabledDetail = buildDetail();
            disabledDetail.setUserId("lockuser02");
            AppException disabledException = Assertions.assertThrows(AppException.class,
                    () -> tradeLockOrderService.lockMarketPayOrder(disabledTeam, disabledDetail,
                            buildTrialBalance(true)));
            Assertions.assertEquals("E0101", disabledException.getCode(), "活动未生效应抛E0101");
        } finally {
            groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                    .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                    .set(GroupBuyActivityPO::getStatus, 1));
            activityConfigCache.evict(ACTIVITY_ID);
        }

        // 不在活动有效时间内（把结束时间改到过去）
        GroupBuyActivityPO activityPO = groupBuyActivityDao.selectOne(new LambdaQueryWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID));
        Date originEndTime = activityPO.getEndTime();
        groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                .set(GroupBuyActivityPO::getEndTime, new Date(System.currentTimeMillis() - 86400000L)));
        activityConfigCache.evict(ACTIVITY_ID);
        try {
            GroupBuyTeamVO expiredTeam = buildTeam(null);
            GroupBuyOrderDetailVO expiredDetail = buildDetail();
            expiredDetail.setUserId("lockuser03");
            AppException expiredException = Assertions.assertThrows(AppException.class,
                    () -> tradeLockOrderService.lockMarketPayOrder(expiredTeam, expiredDetail,
                            buildTrialBalance(true)));
            Assertions.assertEquals("E0102", expiredException.getCode(), "不在有效时间内应抛E0102");
        } finally {
            groupBuyActivityDao.update(null, new LambdaUpdateWrapper<GroupBuyActivityPO>()
                    .eq(GroupBuyActivityPO::getActivityId, ACTIVITY_ID)
                    .set(GroupBuyActivityPO::getEndTime, originEndTime));
            activityConfigCache.evict(ACTIVITY_ID);
        }

        log.info("活动不可用三类错误码校验通过：E0002 / E0101 / E0102");
    }

    private GroupBuyTeamVO buildTeam(String teamId) {
        return GroupBuyTeamVO.builder()
                .teamId(teamId)
                .activityId(ACTIVITY_ID)
                .source(SOURCE)
                .channel(CHANNEL)
                .originalPrice(new BigDecimal("100.00"))
                .deductionPrice(new BigDecimal("10.00"))
                .payPrice(new BigDecimal("90.00"))
                .build();
    }

    private GroupBuyOrderDetailVO buildDetail() {
        return GroupBuyOrderDetailVO.builder()
                .userId(USER_ID)
                .goodsId(GOODS_ID)
                .source(SOURCE)
                .channel(CHANNEL)
                .originalPrice(new BigDecimal("100.00"))
                .deductionPrice(new BigDecimal("10.00"))
                .payPrice(new BigDecimal("90.00"))
                .build();
    }

    /**
     * 构造试算结果：isEnable 表示该用户最终能否参与活动（已含人群命中结果）
     */
    private TrialBalanceEntity buildTrialBalance(boolean enable) {
        return TrialBalanceEntity.builder()
                .isEnable(enable)
                .build();
    }

    /**
     * 清理：按团号删除团记录与明细记录
     */
    private void clean(String teamId) {
        if (null == teamId) {
            return;
        }
        groupBuyOrderListDao.delete(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .eq(GroupBuyOrderListPO::getTeamId, teamId));
        groupBuyOrderDao.delete(new LambdaQueryWrapper<GroupBuyOrderPO>()
                .eq(GroupBuyOrderPO::getTeamId, teamId));
    }

    /**
     * 清理：按 bizId 前缀删除测试用户产生的明细（限次场景下新团号未回填）
     */
    private void cleanUserDetails() {
        groupBuyOrderListDao.delete(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .likeRight(GroupBuyOrderListPO::getBizId, ACTIVITY_ID + "_" + USER_ID + "_"));
    }

}
