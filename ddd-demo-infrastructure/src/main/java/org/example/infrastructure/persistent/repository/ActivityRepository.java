package org.example.infrastructure.persistent.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.domain.activity.model.valobj.SCSkuActivityVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.tag.repository.ICrowdBitmapRepository;
import org.example.infrastructure.cache.ActivityConfigCache;
import org.example.infrastructure.cache.SkuConfigCache;
import org.example.infrastructure.persistent.dao.ICrowdTagsDetailDao;
import org.example.infrastructure.persistent.dao.IGroupBuyActivityDao;
import org.example.infrastructure.persistent.dao.IGroupBuyDiscountDao;
import org.example.infrastructure.persistent.dao.ISCSkuActivityDao;
import org.example.infrastructure.persistent.dao.ISkuDao;
import org.example.infrastructure.persistent.po.CrowdTagsDetailPO;
import org.example.infrastructure.persistent.po.GroupBuyActivityPO;
import org.example.infrastructure.persistent.po.GroupBuyDiscountPO;
import org.example.infrastructure.persistent.po.SCSkuActivityPO;
import org.example.infrastructure.persistent.po.SkuPO;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

import java.util.Date;

/**
 * 拼团活动仓储实现
 * 职责：查库拿 PO，翻译成领域对象（VO）后交给上层——PO 不出基础设施层
 * 字段搬运用 BeanUtils.copyProperties（PO/VO 同名字段自动拷贝），嵌套对象单独 set
 */
@Repository
public class ActivityRepository implements IActivityRepository {

    @Resource
    private IGroupBuyActivityDao groupBuyActivityDao;

    @Resource
    private IGroupBuyDiscountDao groupBuyDiscountDao;

    @Resource
    private ISkuDao skuDao;

    @Resource
    private ISCSkuActivityDao scSkuActivityDao;

    @Resource
    private ICrowdTagsDetailDao crowdTagsDetailDao;

    @Resource
    private ICrowdBitmapRepository crowdBitmapRepository;

    @Resource
    private ActivityConfigCache activityConfigCache;

    @Resource
    private SkuConfigCache skuConfigCache;

    @Override
    public GroupBuyActivityDiscountVO queryGroupBuyActivityDiscountVO(Long activityId) {
        // 两级缓存：本地缓存 → Redis 缓存 → DB
        return activityConfigCache.get(activityId, () -> loadActivityConfigFromDb(activityId));
    }

    /**
     * 从数据库加载活动+折扣配置（缓存未命中时的兜底加载）
     */
    private GroupBuyActivityDiscountVO loadActivityConfigFromDb(Long activityId) {
        // 1. 查活动：按活动ID（活动表已不存渠道维度，渠道投放关系在 sc_sku_activity）
        GroupBuyActivityPO activityPO = groupBuyActivityDao.selectOne(new LambdaQueryWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, activityId));
        if (activityPO == null) {
            return null;
        }

        // 2. 查折扣：活动上挂的 discount_id（业务键，非自增主键，用条件查）
        GroupBuyDiscountPO discountPO = groupBuyDiscountDao.selectOne(new LambdaQueryWrapper<GroupBuyDiscountPO>()
                .eq(GroupBuyDiscountPO::getDiscountId, activityPO.getDiscountId()));
        if (discountPO == null) {
            return null;
        }

        // 3. 组装：同名字段自动拷贝，折扣作为子对象挂进去
        GroupBuyDiscount groupBuyDiscount = new GroupBuyDiscount();
        BeanUtils.copyProperties(discountPO, groupBuyDiscount);

        GroupBuyActivityDiscountVO vo = new GroupBuyActivityDiscountVO();
        BeanUtils.copyProperties(activityPO, vo);
        vo.setGroupBuyDiscount(groupBuyDiscount);
        return vo;
    }

    @Override
    public SCSkuActivityVO querySCSkuActivityBySCGoodsId(String source, String channel, String goodsId) {
        // 本地缓存：投放关系几乎不变，每次试算都读，命中即 0 次网络往返
        return skuConfigCache.getSCSkuActivity(source, channel, goodsId,
                () -> loadSCSkuActivityFromDb(source, channel, goodsId));
    }

    /**
     * 从数据库加载渠道商品投放关系（缓存未命中时的兜底加载）
     */
    private SCSkuActivityVO loadSCSkuActivityFromDb(String source, String channel, String goodsId) {
        // 渠道商品 → 活动ID 的换算，唯一键 (source, channel, goods_id) 保证一条投放关系
        SCSkuActivityPO scSkuActivityPO = scSkuActivityDao.selectOne(new LambdaQueryWrapper<SCSkuActivityPO>()
                .eq(SCSkuActivityPO::getSource, source)
                .eq(SCSkuActivityPO::getChannel, channel)
                .eq(SCSkuActivityPO::getGoodsId, goodsId));
        if (scSkuActivityPO == null) {
            return null;
        }
        return SCSkuActivityVO.builder()
                .source(scSkuActivityPO.getSource())
                .channel(scSkuActivityPO.getChannel())
                .activityId(scSkuActivityPO.getActivityId())
                .goodsId(scSkuActivityPO.getGoodsId())
                .build();
    }

    @Override
    public SkuVO querySkuByGoodsId(String goodsId) {
        // 本地缓存：商品信息几乎不变，每次试算都读，命中即 0 次网络往返
        return skuConfigCache.getSku(goodsId, () -> loadSkuFromDb(goodsId));
    }

    /**
     * 从数据库加载商品信息（缓存未命中时的兜底加载）
     */
    private SkuVO loadSkuFromDb(String goodsId) {
        SkuPO skuPO = skuDao.selectOne(new LambdaQueryWrapper<SkuPO>().eq(SkuPO::getGoodsId, goodsId));
        if (skuPO == null) {
            return null;
        }
        // PO → 领域值对象：字段搬运，原价交给 MarketNode 算折扣
        return SkuVO.builder()
                .goodsId(skuPO.getGoodsId())
                .goodsName(skuPO.getGoodsName())
                .originalPrice(skuPO.getOriginalPrice())
                .imageUrl(skuPO.getImageUrl())
                .source(skuPO.getSource())
                .channel(skuPO.getChannel())
                .build();
    }

    @Override
    public boolean isTagCrowdRange(String tagId, String userId) {
        if (null == tagId || null == userId) {
            return false;
        }
        // 1. 位图优先：位图存在时直接 O(1) 判定，不再查明细表
        if (crowdBitmapRepository.exists(tagId)) {
            return crowdBitmapRepository.isInCrowd(tagId, userId);
        }
        // 2. 位图不存在（人群还没跑批）→ 降级查明细表
        Long count = crowdTagsDetailDao.selectCount(new LambdaQueryWrapper<CrowdTagsDetailPO>()
                .eq(CrowdTagsDetailPO::getTagId, tagId)
                .eq(CrowdTagsDetailPO::getUserId, userId));
        return null != count && count > 0;
    }

    @Override
    public ActivityConfigResponseDTO queryActivityConfig(Long activityId) {
        GroupBuyActivityPO activityPO = groupBuyActivityDao.selectOne(new LambdaQueryWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, activityId));
        if (null == activityPO) {
            return null;
        }
        ActivityConfigResponseDTO configDTO = new ActivityConfigResponseDTO();
        BeanUtils.copyProperties(activityPO, configDTO);
        return configDTO;
    }

    @Override
    public int updateActivityConfig(ActivityConfigUpdateDTO updateDTO) {
        // 乐观锁：update_time 作为版本令牌放进 WHERE 条件
        // 影响 1 行 = 期间无人改过；影响 0 行 = 已被他人修改（冲突），由上层转成明确提示
        LambdaUpdateWrapper<GroupBuyActivityPO> wrapper = new LambdaUpdateWrapper<GroupBuyActivityPO>()
                .eq(GroupBuyActivityPO::getActivityId, updateDTO.getActivityId())
                .eq(GroupBuyActivityPO::getUpdateTime, updateDTO.getUpdateTime())
                .set(GroupBuyActivityPO::getUpdateTime, new Date());
        // 只更新传了值的字段：数据库这些列多为 NOT NULL，传 null 会写坏数据
        if (null != updateDTO.getActivityName()) {
            wrapper.set(GroupBuyActivityPO::getActivityName, updateDTO.getActivityName());
        }
        if (null != updateDTO.getStartTime()) {
            wrapper.set(GroupBuyActivityPO::getStartTime, updateDTO.getStartTime());
        }
        if (null != updateDTO.getEndTime()) {
            wrapper.set(GroupBuyActivityPO::getEndTime, updateDTO.getEndTime());
        }
        if (null != updateDTO.getTarget()) {
            wrapper.set(GroupBuyActivityPO::getTarget, updateDTO.getTarget());
        }
        if (null != updateDTO.getValidTime()) {
            wrapper.set(GroupBuyActivityPO::getValidTime, updateDTO.getValidTime());
        }
        if (null != updateDTO.getTakeLimitCount()) {
            wrapper.set(GroupBuyActivityPO::getTakeLimitCount, updateDTO.getTakeLimitCount());
        }
        if (null != updateDTO.getStatus()) {
            wrapper.set(GroupBuyActivityPO::getStatus, updateDTO.getStatus());
        }
        if (null != updateDTO.getTagId()) {
            wrapper.set(GroupBuyActivityPO::getTagId, updateDTO.getTagId());
        }
        if (null != updateDTO.getTagScope()) {
            wrapper.set(GroupBuyActivityPO::getTagScope, updateDTO.getTagScope());
        }
        return groupBuyActivityDao.update(null, wrapper);
    }

}
