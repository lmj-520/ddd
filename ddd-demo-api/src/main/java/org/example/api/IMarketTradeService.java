package org.example.api;

import org.example.api.dto.GroupBuyProgressRequestDTO;
import org.example.api.dto.GroupBuyProgressResponseDTO;
import org.example.api.dto.LockMarketPayOrderRequestDTO;
import org.example.api.dto.LockMarketPayOrderResponseDTO;
import org.example.api.dto.RefundMarketPayOrderRequestDTO;
import org.example.api.dto.RefundMarketPayOrderResponseDTO;
import org.example.api.response.Response;

import java.util.List;

/**
 * 营销交易服务（对外契约）
 * <p>
 * 接口调用方只依赖本模块，不需要感知 domain / infrastructure。
 * </p>
 */
public interface IMarketTradeService {

    /**
     * 营销锁单
     *
     * @param requestDTO 锁单请求
     * @return 锁单结果
     */
    Response<LockMarketPayOrderResponseDTO> lockMarketPayOrder(LockMarketPayOrderRequestDTO requestDTO) throws Exception;

    /**
     * 查询可参团小组列表
     *
     * @param requestDTO 拼团进度查询请求
     * @return 小组列表
     */
    Response<List<GroupBuyProgressResponseDTO>> queryGroupBuyProgressList(GroupBuyProgressRequestDTO requestDTO) throws Exception;

    /**
     * 营销退单
     * <p>
     * 逆向流程：把已占用的名额与已完成人数退回去，并通知下游做真实退款。
     * </p>
     *
     * @param requestDTO 退单请求（用户 + 外部交易单号）
     * @return 退单结果
     */
    Response<RefundMarketPayOrderResponseDTO> refundMarketPayOrder(RefundMarketPayOrderRequestDTO requestDTO) throws Exception;

}
