package org.example.domain.activity.repository;

import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.SCSkuActivityVO;
import org.example.domain.activity.model.valobj.SkuVO;

/**
 * 拼团活动仓储接口
 * 领域层只声明"要什么能力"，实现在 infrastructure 层（依赖倒置）
 */
public interface IActivityRepository {

    /**
     * 根据活动ID查询拼团活动 + 折扣配置
     */
    GroupBuyActivityDiscountVO queryGroupBuyActivityDiscountVO(Long activityId);

    /**
     * 根据渠道 + 来源 + 商品ID查询投放该商品的活动关联配置
     * 用于把「渠道商品」换算成「活动ID」
     */
    SCSkuActivityVO querySCSkuActivityBySCGoodsId(String source, String channel, String goodsId);

    /**
     * 根据商品ID查询商品信息
     */
    SkuVO querySkuByGoodsId(String goodsId);

    /**
     * 判断用户是否在人群标签范围内
     *
     * @param tagId  人群标签ID
     * @param userId 用户ID
     * @return true=命中人群
     */
    boolean isTagCrowdRange(String tagId, String userId);

    /**
     * 查询活动配置真值（管理端用，不走缓存）
     *
     * @param activityId 活动ID
     * @return 活动配置；不存在时返回 null
     */
    ActivityConfigResponseDTO queryActivityConfig(Long activityId);

    /**
     * 更新活动配置（乐观锁）
     * <p>
     * 以 updateTime 作为版本令牌放进 WHERE 条件：
     * 影响 1 行 = 期间无人修改过；影响 0 行 = 已被他人修改（冲突）。
     * </p>
     *
     * @param updateDTO 更新请求（含乐观锁版本令牌）
     * @return 影响行数
     */
    int updateActivityConfig(ActivityConfigUpdateDTO updateDTO);
}
