package org.example.trigger.http;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.api.IMarketTradeService;
import org.example.api.dto.GroupBuyProgressRequestDTO;
import org.example.api.dto.GroupBuyProgressResponseDTO;
import org.example.api.dto.LockMarketPayOrderRequestDTO;
import org.example.api.dto.LockMarketPayOrderResponseDTO;
import org.example.api.dto.RefundMarketPayOrderRequestDTO;
import org.example.api.dto.RefundMarketPayOrderResponseDTO;
import org.example.api.response.Response;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.domain.trade.service.ITradeRefundOrderService;
import org.example.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 营销交易服务
 * <p>
 * 接口层只做参数绑定与响应包装，业务规则全部在 domain 门面内；
 * 业务异常由 GlobalExceptionHandler 统一转换。
 * </p>
 */
@Slf4j
@RestController
@CrossOrigin("*")
@RequestMapping("/api/v1/gbm/trade/")
public class MarketTradeController implements IMarketTradeService {

    @Resource
    private ITradeLockOrderService tradeOrderService;

    @Resource
    private ITradeRefundOrderService tradeRefundOrderService;

    /**
     * 拼团营销锁单
     */
    @SentinelResource(
            value = "lockMarketPayOrder",
            blockHandler = "lockMarketPayOrderBlockHandler"
    )
    @PostMapping("lock_market_pay_order")
    @Override
    public Response<LockMarketPayOrderResponseDTO> lockMarketPayOrder(
            @RequestBody LockMarketPayOrderRequestDTO requestDTO) throws Exception {
        log.info("营销交易锁单 request:{}", JSON.toJSONString(requestDTO));

        LockMarketPayOrderResponseDTO responseDTO = tradeOrderService.lockMarketPayOrder(requestDTO);

        return Response.success(responseDTO);
    }



    /**
     * 锁单限流降级
     *
     * <p>
     * 【两个硬性要求】
     * 1. 必须 static —— Sentinel 用反射调用兜底方法，不能依赖实例状态
     * 2. 参数 = 被拦截方法全部参数 + 末尾追加 BlockException
     * </p>
     */
    public static Response<LockMarketPayOrderResponseDTO> lockMarketPayOrderBlockHandler(
            LockMarketPayOrderRequestDTO requestDTO, BlockException e) {
        log.warn("锁单接口触发限流 userId:{} resource:{}",
                requestDTO.getUserId(), e.getRule().getResource());
        return Response.build(ResponseCode.RATE_LIMITED);
    }
    /**
     * 查询可参团小组列表
     */
    @PostMapping("query_group_buy_progress")
    @Override
    public Response<List<GroupBuyProgressResponseDTO>> queryGroupBuyProgressList(
            @RequestBody GroupBuyProgressRequestDTO requestDTO) throws Exception {
        log.info("查询可参团小组列表 request:{}", JSON.toJSONString(requestDTO));

        List<GroupBuyProgressResponseDTO> responseDTOList = tradeOrderService.queryGroupBuyProgressList(requestDTO.getActivityId());

        return Response.success(responseDTOList);
    }

    /**
     * 拼团营销退单
     * <p>
     * 逆向流程入口：业务规则全部在 domain 门面内，
     * 这里只做参数绑定与响应包装，异常由 GlobalExceptionHandler 统一转换。
     * </p>
     */
    @PostMapping("refund_market_pay_order")
    @Override
    public Response<RefundMarketPayOrderResponseDTO> refundMarketPayOrder(
            @RequestBody RefundMarketPayOrderRequestDTO requestDTO) throws Exception {
        log.info("营销交易退单 request:{}", JSON.toJSONString(requestDTO));

        RefundMarketPayOrderResponseDTO responseDTO = tradeRefundOrderService.refundMarketPayOrder(requestDTO);

        return Response.success(responseDTO);
    }

}
