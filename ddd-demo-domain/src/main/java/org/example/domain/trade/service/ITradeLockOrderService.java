package org.example.domain.trade.service;

import org.example.api.dto.LockMarketPayOrderRequestDTO;
import org.example.api.dto.LockMarketPayOrderResponseDTO;
import org.example.api.dto.GroupBuyProgressResponseDTO;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.MarketPayOrderEntity;

import java.util.List;

/**
 * 拼团锁单服务接口
 */
public interface ITradeLockOrderService {

    /**
     * 查询未支付的拼单订单（按外部交易单号）
     *
     * @param userId     用户ID
     * @param outTradeNo 外部交易单号
     * @return 拼单营销订单，不存在返回 null
     */
    MarketPayOrderEntity queryNoPayMarketPayOrderByOutTradeNo(String userId, String outTradeNo);

    /**
     * 查询拼团进度
     *
     * @param teamId 拼单组队ID
     * @return 拼团进度
     */
    GroupBuyProgressVO queryGroupBuyProgress(String teamId);

    /**
     * 查询某活动下可参团的小组列表（前台拼团位展示用）
     *
     * @param activityId 活动ID
     * @return 小组列表，含已参团人与还差人数
     */
    List<GroupBuyProgressResponseDTO> queryGroupBuyProgressList(Long activityId);

    /**
     * 锁定拼单营销订单（下单占位，尚未支付）
     *
     * @param team         拼团团队信息（团维度）
     * @param detail       拼单明细信息（人维度）
     * @param trialBalance 优惠试算结果，携带该用户能否参与活动的判定结果
     * @return 拼单营销订单
     */
    MarketPayOrderEntity lockMarketPayOrder(GroupBuyTeamVO team,
            GroupBuyOrderDetailVO detail,
            TrialBalanceEntity trialBalance) throws Exception;

    /**
     * 拼团锁单（对外入口）
     * <p>
     * 内部完成幂等拦截、优惠试算与团/人维度组装，再走领域锁单规则落库，
     * 最后把领域订单翻译成对外应答。
     * </p>
     *
     * @param requestDTO 锁单请求
     * @return 锁单应答
     */
    LockMarketPayOrderResponseDTO lockMarketPayOrder(LockMarketPayOrderRequestDTO requestDTO) throws Exception;

}
