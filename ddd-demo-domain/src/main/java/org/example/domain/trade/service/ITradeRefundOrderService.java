package org.example.domain.trade.service;

import org.example.api.dto.RefundMarketPayOrderRequestDTO;
import org.example.api.dto.RefundMarketPayOrderResponseDTO;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;

import java.util.List;

/**
 * 退单（逆向流程）服务接口
 * <p>
 * 正向流程是「锁单 → 结算」，逆向流程就是「退单」：
 * 把已锁定的名额与已完成的人数退回去，同时通知下游做真实退款。
 * </p>
 */
public interface ITradeRefundOrderService {

    /**
     * 发起退单
     * <p>
     * 走退单规则责任链：加载订单与团 → 幂等校验 → 按「团状态 × 订单状态」选策略执行退单。
     * </p>
     *
     * @param tradeRefundCommandEntity 退单命令（用户 + 外部交易单号 + 渠道来源）
     * @return 退单行为结果（成功 / 重复退单）
     */
    TradeRefundBehaviorEntity refundOrder(TradeRefundCommandEntity tradeRefundCommandEntity) throws Exception;

    /**
     * 营销退单（对外入口）
     * <p>
     * 校验入参 → 组装退单命令 → 走退单规则链 → 把退单行为翻译成对外应答。
     * </p>
     *
     * @param requestDTO 退单请求
     * @return 退单应答
     */
    RefundMarketPayOrderResponseDTO refundMarketPayOrder(RefundMarketPayOrderRequestDTO requestDTO) throws Exception;

    /**
     * 恢复锁单量（退单成功后的逆向库存操作）
     * <p>
     * 由退单成功消息驱动：按退单类型找到对应策略，由策略决定要不要把名额还回去。
     * </p>
     *
     * @param teamRefundSuccess 退单成功消息
     */
    void restoreTeamLockStock(TeamRefundSuccess teamRefundSuccess) throws Exception;

    /**
     * 查询超时未支付的订单（补偿退单任务用）
     *
     * @return 超时未支付订单列表
     */
    List<GroupBuyOrderDetailVO> queryTimeoutUnpaidOrderList();

}
