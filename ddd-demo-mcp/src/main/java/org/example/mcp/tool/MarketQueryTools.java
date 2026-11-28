package org.example.mcp.tool;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import org.example.api.dto.GoodsMarketRequestDTO;
import org.example.api.dto.GoodsMarketResponseDTO;
import org.example.domain.activity.service.IIndexGroupBuyMarketService;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springaicommunity.mcp.annotation.McpTool;
import org.springaicommunity.mcp.annotation.McpToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.text.SimpleDateFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 拼团营销试算 —— MCP 工具集（一）
 * <p>
 * 只暴露只读能力：优惠试算。写操作（锁单、改配置）不注册成 tool，
 * 因为模型误判参数会造成脏订单或资损。
 * </p>
 * <p>
 * 入参说明：本工具对应的底层试算链路 {@code RootNode} 强制要求
 * userId / goodsId / source / channel 四项非空，缺一即抛
 * {@code ILLEGAL_PARAMETER}。所以 userId 与 goodsId 是必填，
 * source / channel 允许省略，由本层用配置默认值兜底。
 * </p>
 */
@Component
public class MarketQueryTools {

    private static final Logger log = LoggerFactory.getLogger(MarketQueryTools.class);

    /** 复用已有的 Sentinel 流控规则名（与 HTTP 侧 queryGroupBuyMarketConfig 同一个资源） */
    private static final String RESOURCE = "queryGroupBuyMarketConfig";

    private final IIndexGroupBuyMarketService marketService;

    /** source 缺省值：来源端，对应 sc_sku_activity.source */
    @Value("${mcp.market.default-source:s01}")
    private String defaultSource;

    /** channel 缺省值：推广渠道，对应 sc_sku_activity.channel */
    @Value("${mcp.market.default-channel:c01}")
    private String defaultChannel;

    public MarketQueryTools(IIndexGroupBuyMarketService marketService) {
        this.marketService = marketService;
    }

    /**
     * 查询商品参与拼团营销活动的优惠试算结果
     * <p>
     * 返回原价、优惠金额、实付价格、成团人数与活动有效期。
     * 商品未配置营销活动、或活动未生效时返回结构化错误码。
     * </p>
     */
    @McpTool(name = "query_group_buy_market_config",
            description = "查询指定商品参与拼团营销活动的优惠试算结果。"
                    + "返回原价 originalPrice、优惠金额 deductionPrice、实付价格 payPrice、成团目标人数 targetCount、"
                    + "活动起止时间以及命中人群与否。"
                    + "商品没有配置营销活动、或活动当前不可参与时，success=false 并给出错误码与原因。")
    public Map<String, Object> queryGroupBuyMarketConfig(
            @McpToolParam(description = "商品ID，字符串形式，例如 \"9890001\"。必须是系统中已存在的商品ID",
                    required = true) String goodsId,
            @McpToolParam(description = "用户ID，用于判断用户是否命中活动限定人群（人群标签）。"
                    + "必须是系统中存在的用户ID，例如 \"user_1001\"",
                    required = true) String userId,
            @McpToolParam(description = "来源端标识，H5 / APP / 小程序等渠道编码，默认 \"s01\"。一般无需指定",
                    required = false) String source,
            @McpToolParam(description = "推广渠道编码，默认 \"c01\"。一般无需指定",
                    required = false) String channel) {

        String realSource = (source == null || source.isBlank()) ? defaultSource : source.trim();
        String realChannel = (channel == null || channel.isBlank()) ? defaultChannel : channel.trim();

        GoodsMarketRequestDTO requestDTO = GoodsMarketRequestDTO.builder()
                .userId(userId)
                .goodsId(goodsId)
                .source(realSource)
                .channel(realChannel)
                .build();

        // 编程式限流：MCP 端点由 RouterFunctionMapping 分发，工具方法由框架反射调用，
        // @SentinelResource 依赖的 AOP 代理不保证命中；用 SphU 显式 entry 才能确保规则一定生效，
        // 且资源名与 HTTP 侧共用同一份规则，改一处两边同时生效。
        try (Entry entry = SphU.entry(RESOURCE)) {
            GoodsMarketResponseDTO responseDTO = marketService.queryMarketConfig(requestDTO);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("activityId", responseDTO.getActivityId());
            result.put("goodsId", responseDTO.getGoodsId());
            result.put("goodsName", responseDTO.getGoodsName());
            result.put("originalPrice", responseDTO.getOriginalPrice());
            result.put("deductionPrice", responseDTO.getDeductionPrice());
            result.put("payPrice", responseDTO.getPayPrice());
            result.put("targetCount", responseDTO.getTargetCount());
            result.put("startTime", formatDate(responseDTO.getStartTime()));
            result.put("endTime", formatDate(responseDTO.getEndTime()));
            result.put("isVisible", responseDTO.getIsVisible());
            result.put("isEnable", responseDTO.getIsEnable());
            result.put("source", responseDTO.getSource());
            result.put("channel", responseDTO.getChannel());
            return result;
        } catch (BlockException e) {
            log.warn("MCP 试算被限流, resource={}, goodsId={}, userId={}", RESOURCE, goodsId, userId);
            return failure(ResponseCode.RATE_LIMITED);
        } catch (AppException e) {
            log.warn("MCP 试算业务异常, code={}, info={}, goodsId={}, userId={}",
                    e.getCode(), e.getInfo(), goodsId, userId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", false);
            result.put("code", e.getCode());
            result.put("info", e.getInfo());
            return result;
        } catch (Exception e) {
            log.error("MCP 试算异常, goodsId={}, userId={}", goodsId, userId, e);
            return failure(ResponseCode.UN_ERROR);
        }
    }

    private Map<String, Object> failure(ResponseCode responseCode) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("code", responseCode.getCode());
        result.put("info", responseCode.getInfo());
        return result;
    }

    private String formatDate(java.util.Date date) {
        return date == null ? null : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

}
