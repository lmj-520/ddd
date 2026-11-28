package org.example.test;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.MarketPayOrderEntity;
import org.example.domain.trade.model.entity.TradePaySuccessEntity;
import org.example.api.dto.RefundMarketPayOrderResponseDTO;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.domain.trade.service.ITradeRefundOrderService;
import org.example.domain.trade.service.ITradeSettlementOrderService;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.dao.INotifyTaskDao;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderPO;
import org.example.infrastructure.persistent.po.NotifyTaskPO;
import org.example.infrastructure.redis.IRedisService;
import org.example.infrastructure.redis.TeamStockRedisKey;
import org.example.types.exception.AppException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 拼团交易退单业务测试
 * 覆盖：未支付未成团退单 / 已支付未成团退单 / 已支付已成团退单 / 重复退单幂等 / 单号不存在
 */
@Slf4j
@SpringBootTest
public class TradeRefundOrderTest {

    private static final Long ACTIVITY_ID = 100123L;

    private static final String GOODS_ID = "9890001";

    private static final String SOURCE = "s01";

    private static final String CHANNEL = "c01";

    @Resource
    private ITradeRefundOrderService tradeRefundOrderService;

    @Resource
    private ITradeLockOrderService tradeLockOrderService;

    @Resource
    private ITradeSettlementOrderService tradeSettlementOrderService;

    @Resource
    private IGroupBuyOrderDao groupBuyOrderDao;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Resource
    private INotifyTaskDao notifyTaskDao;

    @Resource
    private IRedisService redisService;

    /**
     * 场景一：未支付、未成团退单 —— 明细置退单态(3)，团锁单量回退
     */
    @Test
    public void test_refundMarketPayOrder_unpaid() throws Exception {
        String userId = "refunduser01";
        String outTradeNo = "rf0001";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();

            RefundMarketPayOrderResponseDTO behavior = tradeRefundOrderService.refundMarketPayOrder(
                    buildRefundRequest(userId, outTradeNo));

            Assertions.assertNotNull(behavior, "退单行为不应为null");
            Assertions.assertEquals("success", behavior.getCode(), "退单应成功");
            Assertions.assertEquals(teamId, behavior.getTeamId(), "退单行为应返回团号");

            // 明细：状态 0初始 → 3退单
            GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getOutTradeNo, outTradeNo));
            Assertions.assertEquals(3, detailPO.getStatus(), "退单后明细状态应为退单态3");

            // 团：锁单量 1 → 0，状态仍为拼团中
            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(0, teamPO.getLockCount(), "退单后团锁单量应回退为0");
            Assertions.assertEquals(0, teamPO.getStatus(), "未成团退单后团状态仍应为拼团中");

            // 退单通知任务（本地消息表）已写入
            NotifyTaskPO notifyTaskPO = notifyTaskDao.selectOne(new LambdaQueryWrapper<NotifyTaskPO>()
                    .eq(NotifyTaskPO::getTeamId, teamId)
                    .eq(NotifyTaskPO::getNotifyCategory, "trade_unpaid2refund"));
            Assertions.assertNotNull(notifyTaskPO, "退单应写入本地消息表任务");
            Assertions.assertTrue(notifyTaskPO.getParameterJson().contains("unpaid_unlock"), "退单消息应带退单类型");

            log.info("未支付未成团退单成功 teamId:{} lockCount:{}", teamId, teamPO.getLockCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景二：已支付、未成团退单 —— 明细置退单态(3)，团锁单量与完成量一起回退
     */
    @Test
    public void test_refundMarketPayOrder_paidUnformed() throws Exception {
        String userId = "refunduser02";
        String outTradeNo = "rf0002";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();
            tradeSettlementOrderService.settlementMarketPayOrder(buildPaySuccess(userId, outTradeNo));

            RefundMarketPayOrderResponseDTO behavior = tradeRefundOrderService.refundMarketPayOrder(
                    buildRefundRequest(userId, outTradeNo));
            Assertions.assertEquals("success", behavior.getCode(), "退单应成功");

            GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getOutTradeNo, outTradeNo));
            Assertions.assertEquals(3, detailPO.getStatus(), "退单后明细状态应为退单态3");

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(0, teamPO.getLockCount(), "退单后团锁单量应回退为0");
            Assertions.assertEquals(0, teamPO.getCompleteCount(), "退单后团完成量应回退为0");
            Assertions.assertEquals(0, teamPO.getStatus(), "未成团退单后团状态仍应为拼团中");

            log.info("已支付未成团退单成功 teamId:{} completeCount:{}", teamId, teamPO.getCompleteCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景三：已支付、已成团退单 —— 团状态推进为「完成-含退单」(3)
     */
    @Test
    public void test_refundMarketPayOrder_paidFormed() throws Exception {
        String teamId = null;
        try {
            // 三个用户先后锁单进同一个团
            for (int i = 1; i <= 3; i++) {
                MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(teamId),
                        buildDetail("refundfull0" + i, "rff00" + i), buildTrialBalance(true));
                teamId = order.getTeamId();
            }
            // 依次结算成团
            for (int i = 1; i <= 3; i++) {
                tradeSettlementOrderService.settlementMarketPayOrder(
                        buildPaySuccess("refundfull0" + i, "rff00" + i));
            }

            RefundMarketPayOrderResponseDTO behavior = tradeRefundOrderService.refundMarketPayOrder(
                    buildRefundRequest("refundfull01", "rff001"));
            Assertions.assertEquals("success", behavior.getCode(), "退单应成功");

            GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getOutTradeNo, "rff001"));
            Assertions.assertEquals(3, detailPO.getStatus(), "退单后明细状态应为退单态3");

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(2, teamPO.getCompleteCount(), "已成团退单后团完成量应为2");
            Assertions.assertEquals(3, teamPO.getStatus(), "已成团退单后团状态应为完成含退单3");

            log.info("已支付已成团退单成功 teamId:{} status:{}", teamId, teamPO.getStatus());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景四：重复退单幂等 —— 同一单退两次，第二次直接返回「重复退单」，团计数不重复回退
     */
    @Test
    public void test_refundMarketPayOrder_idempotent() throws Exception {
        String userId = "refunduser03";
        String outTradeNo = "rf0003";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();

            tradeRefundOrderService.refundMarketPayOrder(buildRefundRequest(userId, outTradeNo));
            RefundMarketPayOrderResponseDTO repeat = tradeRefundOrderService.refundMarketPayOrder(
                    buildRefundRequest(userId, outTradeNo));

            Assertions.assertEquals("repeat", repeat.getCode(), "重复退单应返回repeat");

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(0, teamPO.getLockCount(), "重复退单不应重复回退锁单量");

            log.info("重复退单幂等校验通过 teamId:{} lockCount:{}", teamId, teamPO.getLockCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景五：规则链拦截 —— 单号不存在(E0104)
     */
    @Test
    public void test_refundMarketPayOrder_ruleFilter() throws Exception {
        AppException notExistException = Assertions.assertThrows(AppException.class,
                () -> tradeRefundOrderService.refundMarketPayOrder(
                        buildRefundRequest("refunduser04", "rf9999")));
        Assertions.assertEquals("E0104", notExistException.getCode(), "单号不存在应抛E0104");

        log.info("退单规则链错误码校验通过：E0104");
    }

    /**
     * 场景六：Redis 库存与数据库同步 —— 退单后 Redis cnt 与 DB lock_count 同步下降，后续参团能进
     * <p>
     * 对应设计文档 §6.2 验证要点第 3 条：名额外流了但 Redis 仍占着，
     * 下一个人参团会被 Redis 判满挡住，团就废了。所以必须两侧一起降。
     * </p>
     */
    @Test
    public void test_refundMarketPayOrder_redisStockSyncWithDb() throws Exception {
        String userId = "refunduser05";
        String outTradeNo = "rf0005";
        String teamId = null;
        try {
            // 第一个用户开团（占位计数初值 1 = 团主已占）
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();

            String cntKey = TeamStockRedisKey.cntKey(ACTIVITY_ID, teamId);
            Integer cntBefore = redisService.getValue(cntKey);
            Assertions.assertEquals(1, cntBefore, "开团后 Redis 占用计数应为 1（团主已占）");

            // 退单：DB lock_count 与 Redis cnt 应同步下降
            tradeRefundOrderService.refundMarketPayOrder(buildRefundRequest(userId, outTradeNo));

            Integer cntAfter = redisService.getValue(cntKey);
            Assertions.assertEquals(0, cntAfter, "退单后 Redis 占用计数应退号为 0");

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(0, teamPO.getLockCount(), "退单后 DB 锁单量应为 0");
            Assertions.assertEquals(cntAfter, teamPO.getLockCount(), "Redis cnt 与 DB lock_count 必须同步");

            // 名额已还回：后续用户能进这个团
            MarketPayOrderEntity second = tradeLockOrderService.lockMarketPayOrder(buildTeam(teamId),
                    buildDetail("refunduser06", "rf0006"), buildTrialBalance(true));
            Assertions.assertEquals(teamId, second.getTeamId(), "退单后后续用户应能参团进同一个团");

            GroupBuyOrderPO teamPOAfter = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(1, teamPOAfter.getLockCount(), "后续参团后 DB 锁单量应回到 1");

            log.info("退单-Redis与DB库存同步校验通过 teamId:{} cntBefore:{} cntAfter:{}",
                    teamId, cntBefore, cntAfter);
        } finally {
            clean(teamId);
        }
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

    private GroupBuyOrderDetailVO buildDetail(String userId, String outTradeNo) {
        return GroupBuyOrderDetailVO.builder()
                .userId(userId)
                .goodsId(GOODS_ID)
                .source(SOURCE)
                .channel(CHANNEL)
                .outTradeNo(outTradeNo)
                .originalPrice(new BigDecimal("100.00"))
                .deductionPrice(new BigDecimal("10.00"))
                .payPrice(new BigDecimal("90.00"))
                .build();
    }

    private TradePaySuccessEntity buildPaySuccess(String userId, String outTradeNo) {
        return TradePaySuccessEntity.builder()
                .source(SOURCE)
                .channel(CHANNEL)
                .userId(userId)
                .outTradeNo(outTradeNo)
                .outTradeTime(new Date())
                .build();
    }

    private org.example.api.dto.RefundMarketPayOrderRequestDTO buildRefundRequest(String userId, String outTradeNo) {
        return org.example.api.dto.RefundMarketPayOrderRequestDTO.builder()
                .userId(userId)
                .outTradeNo(outTradeNo)
                .source(SOURCE)
                .channel(CHANNEL)
                .build();
    }

    private TrialBalanceEntity buildTrialBalance(boolean enable) {
        return TrialBalanceEntity.builder()
                .isEnable(enable)
                .build();
    }

    /**
     * 清理：按团号删除团记录、明细记录、退单通知任务与 Redis 团库存
     */
    private void clean(String teamId) {
        if (null == teamId) {
            return;
        }
        notifyTaskDao.delete(new LambdaQueryWrapper<NotifyTaskPO>()
                .eq(NotifyTaskPO::getTeamId, teamId));
        groupBuyOrderListDao.delete(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .eq(GroupBuyOrderListPO::getTeamId, teamId));
        groupBuyOrderDao.delete(new LambdaQueryWrapper<GroupBuyOrderPO>()
                .eq(GroupBuyOrderPO::getTeamId, teamId));
        // Redis 团库存有 TTL，但测试数据要立刻清干净，避免下一轮用例读到脏计数
        redisService.remove(TeamStockRedisKey.cntKey(ACTIVITY_ID, teamId));
        redisService.remove(TeamStockRedisKey.targetKey(ACTIVITY_ID, teamId));
    }

}
