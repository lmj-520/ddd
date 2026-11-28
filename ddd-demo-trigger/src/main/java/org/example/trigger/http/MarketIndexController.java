package org.example.trigger.http;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.api.IMarketIndexService;
import org.example.api.dto.GoodsMarketRequestDTO;
import org.example.api.dto.GoodsMarketResponseDTO;
import org.example.api.response.Response;
import org.example.domain.activity.service.IIndexGroupBuyMarketService;
import org.example.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 营销首页服务
 */
@Slf4j
@RestController
@CrossOrigin("*")
@RequestMapping("/api/v1/gbm/index/")
public class MarketIndexController implements IMarketIndexService {

    @Resource
    private IIndexGroupBuyMarketService indexGroupBuyMarketService;

    /**
     * 查询拼团营销配置
     * <p>
     * 【限流点】读接口
     * 资源名必须与 yml 中的 resource 完全一致，否则规则不会生效。
     * </p>
     */
    @SentinelResource(
            value = "queryGroupBuyMarketConfig",
            blockHandler = "queryGroupBuyMarketConfigBlockHandler"
    )
    @PostMapping("query_group_buy_market_config")
    @Override
    public Response<GoodsMarketResponseDTO> queryGroupBuyMarketConfig(
            @RequestBody GoodsMarketRequestDTO requestDTO) throws Exception {
        log.info("查询拼团营销配置 request:{}", JSON.toJSONString(requestDTO));

        GoodsMarketResponseDTO responseDTO = indexGroupBuyMarketService.queryMarketConfig(requestDTO);

        return Response.success(responseDTO);
    }

    /**
     * 查询配置限流降级
     * <p>
     * 【两个硬性要求】
     * 1. 必须 static —— Sentinel 用反射调用兜底方法，不能依赖实例状态
     * 2. 参数 = 被拦截方法全部参数 + 末尾追加 BlockException
     * </p>
     */
    public static Response<GoodsMarketResponseDTO> queryGroupBuyMarketConfigBlockHandler(
            GoodsMarketRequestDTO requestDTO, BlockException e) {
        log.warn("查询拼团营销配置触发限流 resource:{}", e.getRule().getResource());
        return Response.build(ResponseCode.RATE_LIMITED);
    }

}
