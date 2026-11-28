package org.example.test;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.MarketPayOrderEntity;
import org.example.domain.trade.model.entity.TradePaySettlementEntity;
import org.example.domain.trade.model.entity.TradePaySuccessEntity;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.domain.trade.service.ITradeSettlementOrderService;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.dao.IScBlackInterceptDao;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderPO;
import org.example.infrastructure.persistent.po.ScBlackInterceptPO;
import org.example.types.exception.AppException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 拼团交易结算业务测试
 * 覆盖：正常结算 / 满员成团 / 重复结算幂等 / 单号不存在 / 渠道黑名单 / 超出团有效期
 */
@Slf4j
@SpringBootTest
public class TradeSettlementOrderTest {

    private static final Long ACTIVITY_ID = 100123L;

    private static final String GOODS_ID = "9890001";

    private static final String SOURCE = "s01";

    private static final String CHANNEL = "c01";

    @Resource
    private ITradeSettlementOrderService tradeSettlementOrderService;

    @Resource
    private ITradeLockOrderService tradeLockOrderService;

    @Resource
    private IGroupBuyOrderDao groupBuyOrderDao;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Resource
    private IScBlackInterceptDao scBlackInterceptDao;

    /**
     * 场景一：正常结算 —— 明细置完成 + 团完成人数 +1，团状态仍为拼单中
     */
    @Test
    public void test_settlementMarketPayOrder_normal() throws Exception {
        String userId = "settleuser01";
        String outTradeNo = "sl0001";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();

            TradePaySettlementEntity result = tradeSettlementOrderService
                    .settlementMarketPayOrder(buildPaySuccess(userId, outTradeNo));
            Assertions.assertNotNull(result, "结算结果不应为null");
            Assertions.assertEquals(teamId, result.getTeamId(), "结算结果应返回团号");
            Assertions.assertEquals(ACTIVITY_ID, result.getActivityId(), "结算结果应返回活动ID");
            Assertions.assertEquals(outTradeNo, result.getOutTradeNo(), "结算结果应返回外部交易单号");
            Assertions.assertEquals(userId, result.getUserId());

            // 明细：状态 0初始 → 1完成，并记录外部交易时间
            GroupBuyOrderListPO detailPO = groupBuyOrderListDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                    .eq(GroupBuyOrderListPO::getOutTradeNo, outTradeNo));
            Assertions.assertNotNull(detailPO, "拼单明细应存在");
            Assertions.assertEquals(1, detailPO.getStatus(), "结算后明细状态应为完成");
            Assertions.assertNotNull(detailPO.getOutTradeTime(), "结算后应记录外部交易时间");

            // 团：完成人数 0 → 1，目标 3 人未满，状态仍为拼团中
            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(1, teamPO.getCompleteCount(), "结算后团完成人数应为1");
            Assertions.assertEquals(0, teamPO.getStatus(), "未满员时团状态应为拼团中");

            log.info("正常结算成功 teamId:{} completeCount:{}", teamId, teamPO.getCompleteCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景二：满员成团 —— 3 人成团，最后一人结算后团状态推进为完成
     */
    @Test
    public void test_settlementMarketPayOrder_teamComplete() throws Exception {
        String teamId = null;
        try {
            // 三个用户先后锁单进同一个团
            for (int i = 1; i <= 3; i++) {
                String userId = "settlefull0" + i;
                String outTradeNo = "sf00" + i;
                MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(teamId),
                        buildDetail(userId, outTradeNo), buildTrialBalance(true));
                teamId = order.getTeamId();
            }

            // 依次结算
            for (int i = 1; i <= 3; i++) {
                tradeSettlementOrderService.settlementMarketPayOrder(
                        buildPaySuccess("settlefull0" + i, "sf00" + i));
            }

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(3, teamPO.getCompleteCount(), "成团后完成人数应为3");
            Assertions.assertEquals(1, teamPO.getStatus(), "成团后团状态应为完成");

            log.info("满员成团成功 teamId:{} completeCount:{} status:{}",
                    teamId, teamPO.getCompleteCount(), teamPO.getStatus());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景三：重复结算幂等 —— 同一单结算两次，完成人数不重复累加
     */
    @Test
    public void test_settlementMarketPayOrder_idempotent() throws Exception {
        String userId = "settleuser02";
        String outTradeNo = "sl0002";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();

            tradeSettlementOrderService.settlementMarketPayOrder(buildPaySuccess(userId, outTradeNo));
            tradeSettlementOrderService.settlementMarketPayOrder(buildPaySuccess(userId, outTradeNo));

            GroupBuyOrderPO teamPO = groupBuyOrderDao.selectOne(new LambdaQueryWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId));
            Assertions.assertEquals(1, teamPO.getCompleteCount(), "重复结算完成人数不应累加");

            log.info("重复结算幂等校验通过 teamId:{} completeCount:{}", teamId, teamPO.getCompleteCount());
        } finally {
            clean(teamId);
        }
    }

    /**
     * 场景四：规则链拦截 —— 单号不存在(E0104) / 渠道黑名单(E0105) / 超出团有效期(E0106)
     */
    @Test
    public void test_settlementMarketPayOrder_ruleFilter() throws Exception {
        // 单号不存在
        AppException notExistException = Assertions.assertThrows(AppException.class,
                () -> tradeSettlementOrderService.settlementMarketPayOrder(
                        buildPaySuccess("settleuser03", "sl9999")));
        Assertions.assertEquals("E0104", notExistException.getCode(), "单号不存在应抛E0104");

        // 渠道黑名单拦截
        ScBlackInterceptPO blackPO = new ScBlackInterceptPO();
        blackPO.setSource(SOURCE);
        blackPO.setChannel(CHANNEL);
        scBlackInterceptDao.insert(blackPO);
        try {
            AppException blackException = Assertions.assertThrows(AppException.class,
                    () -> tradeSettlementOrderService.settlementMarketPayOrder(
                            buildPaySuccess("settleuser03", "sl0003")));
            Assertions.assertEquals("E0105", blackException.getCode(), "渠道黑名单应抛E0105");
        } finally {
            scBlackInterceptDao.delete(new LambdaQueryWrapper<ScBlackInterceptPO>()
                    .eq(ScBlackInterceptPO::getSource, SOURCE)
                    .eq(ScBlackInterceptPO::getChannel, CHANNEL));
        }

        // 超出团有效期：把团有效截止时间改到过去
        String userId = "settleuser04";
        String outTradeNo = "sl0004";
        String teamId = null;
        try {
            MarketPayOrderEntity order = tradeLockOrderService.lockMarketPayOrder(buildTeam(null),
                    buildDetail(userId, outTradeNo), buildTrialBalance(true));
            teamId = order.getTeamId();
            groupBuyOrderDao.update(null, new LambdaUpdateWrapper<GroupBuyOrderPO>()
                    .eq(GroupBuyOrderPO::getTeamId, teamId)
                    .set(GroupBuyOrderPO::getValidTime, new Date(System.currentTimeMillis() - 86400000L)));

            AppException expiredException = Assertions.assertThrows(AppException.class,
                    () -> tradeSettlementOrderService.settlementMarketPayOrder(buildPaySuccess(userId, outTradeNo)));
            Assertions.assertEquals("E0106", expiredException.getCode(), "超出团有效期应抛E0106");
        } finally {
            clean(teamId);
        }

        log.info("结算规则链三类错误码校验通过：E0104 / E0105 / E0106");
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

    /**
     * 构造支付成功入参：外部交易时间取当前时间（落在团有效期内）
     */
    private TradePaySuccessEntity buildPaySuccess(String userId, String outTradeNo) {
        return TradePaySuccessEntity.builder()
                .source(SOURCE)
                .channel(CHANNEL)
                .userId(userId)
                .outTradeNo(outTradeNo)
                .outTradeTime(new Date())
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

}
