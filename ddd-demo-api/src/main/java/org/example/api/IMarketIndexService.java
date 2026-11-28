package org.example.api;

import org.example.api.dto.GoodsMarketRequestDTO;
import org.example.api.dto.GoodsMarketResponseDTO;
import org.example.api.response.Response;

/**
 * 营销首页服务（对外契约）
 * <p>
 * 接口调用方只依赖本模块，不需要感知 domain / infrastructure。
 * </p>
 */
public interface IMarketIndexService {

    /**
     * 查询拼团营销配置
     *
     * @param requestDTO 营销商品请求
     * @return 营销配置信息
     */
    Response<GoodsMarketResponseDTO> queryGroupBuyMarketConfig(GoodsMarketRequestDTO requestDTO) throws Exception;

}
