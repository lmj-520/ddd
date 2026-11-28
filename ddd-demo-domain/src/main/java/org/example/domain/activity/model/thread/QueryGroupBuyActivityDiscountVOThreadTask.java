package org.example.domain.activity.model.thread;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.SCSkuActivityVO;
import java.util.concurrent.Callable;

/**
 * 活动配置查询线程任务（两段式）
 * 1. 已知活动ID（交易域场景）→ 直接按ID查活动配置，跳过第一段
 * 2. 未知活动ID（营销试算场景）→ 先查渠道商品关联表换算出活动ID，再按ID查活动配置
 */
public class QueryGroupBuyActivityDiscountVOThreadTask implements Callable<GroupBuyActivityDiscountVO> {

    private final IActivityRepository repository;

    /** 活动ID，可为空 */
    private final Long activityId;

    private final String source;

    private final String channel;

    private final String goodsId;


    public QueryGroupBuyActivityDiscountVOThreadTask (Long activityId, String source, String channel, String goodsId, IActivityRepository repository) {
        this.activityId = activityId;
        this.source = source;
        this.channel = channel;
        this.goodsId = goodsId;
        this.repository = repository;
    }

    @Override
    public GroupBuyActivityDiscountVO call () throws Exception {
        // 1. 判断是否存在可用的活动ID
        Long availableActivityId = activityId;
        if (null == activityId) {
            // 2. 查询渠道商品活动配置关联关系，换算出活动ID
            SCSkuActivityVO scSkuActivityVO = repository.querySCSkuActivityBySCGoodsId(source, channel, goodsId);
            if (null == scSkuActivityVO) {
                return null;
            }
            availableActivityId = scSkuActivityVO.getActivityId();
        }
        // 3. 按活动ID查询活动配置 + 折扣配置
        return repository.queryGroupBuyActivityDiscountVO(availableActivityId);
    }
}
