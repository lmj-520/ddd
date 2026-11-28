package org.example.infrastructure.persistent.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.tag.model.entity.CrowdTagsEntity;
import org.example.domain.tag.model.entity.CrowdTagsTaskEntity;
import org.example.domain.tag.repository.ITagRepository;
import org.example.infrastructure.persistent.dao.ICrowdTagsDao;
import org.example.infrastructure.persistent.dao.ICrowdTagsDetailDao;
import org.example.infrastructure.persistent.dao.ICrowdTagsTaskDao;
 import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.po.CrowdTagsDetailPO;
import org.example.infrastructure.persistent.po.CrowdTagsPO;
import org.example.infrastructure.persistent.po.CrowdTagsTaskPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 人群标签仓储实现
 * 职责：查库拿 PO，翻译成领域对象（Entity）后交给上层——PO 不出基础设施层
 * 查询用 MyBatis-Plus 条件构造器编码实现，不写 XML
 */
@Slf4j
@Repository
public class TagRepository implements ITagRepository {

    @Resource
    private ICrowdTagsDao crowdTagsDao;

    @Resource
    private ICrowdTagsDetailDao crowdTagsDetailDao;

    @Resource
    private ICrowdTagsTaskDao crowdTagsTaskDao;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Override
    public CrowdTagsTaskEntity queryCrowdTagsTaskEntity(String tagId, String batchId) {
        // 1. 按 标签ID + 批次ID 定位跑批任务
        CrowdTagsTaskPO taskPO = crowdTagsTaskDao.selectOne(new LambdaQueryWrapper<CrowdTagsTaskPO>()
                .eq(CrowdTagsTaskPO::getTagId, tagId)
                .eq(CrowdTagsTaskPO::getBatchId, batchId));
        if (null == taskPO) {
            return null;
        }
        // 2. PO → 领域对象
        CrowdTagsTaskEntity taskEntity = new CrowdTagsTaskEntity();
        BeanUtils.copyProperties(taskPO, taskEntity);
        return taskEntity;
    }

    @Override
    public CrowdTagsEntity queryCrowdTagsEntity(String tagId) {
        // 1. 按标签ID查人群标签定义
        CrowdTagsPO tagsPO = crowdTagsDao.selectOne(new LambdaQueryWrapper<CrowdTagsPO>()
                .eq(CrowdTagsPO::getTagId, tagId));
        if (null == tagsPO) {
            return null;
        }
        // 2. PO → 领域对象
        CrowdTagsEntity tagsEntity = new CrowdTagsEntity();
        BeanUtils.copyProperties(tagsPO, tagsEntity);
        return tagsEntity;
    }

    @Override
    public void addCrowdTagsUserId(String tagId, String userId) {
        // 1. 组装人群明细，插入 crowd_tags_detail
        CrowdTagsDetailPO detailPO = new CrowdTagsDetailPO();
        detailPO.setTagId(tagId);
        detailPO.setUserId(userId);
        try {
            crowdTagsDetailDao.insert(detailPO);
        } catch (DuplicateKeyException e) {
            // 2. 唯一索引 uq_tag_user(tag_id + user_id) 冲突，说明该用户已在此人群中，幂等忽略
            log.info("用户已存在于人群标签中，忽略重复添加。tagId:{}，userId:{}", tagId, userId);
        }
    }

    @Override
    public void updateCrowdTagsStatistics(String tagId, int count) {
        // 全量重算语义：直接覆盖统计量（参考源码的 XML 是增量累加，那是"增量同步人群"的场景）
        crowdTagsDao.update(null, Wrappers.<CrowdTagsPO>lambdaUpdate()
                .set(CrowdTagsPO::getStatistics, count)
                .eq(CrowdTagsPO::getTagId, tagId));
    }

    @Override
    public List<String> collectUserIds(String tagId, int days, int times) {
        // 统计周期起点：当前时间往前推 days 天
        Date startTime = Date.from(LocalDateTime.now()
                .minusDays(days)
                .atZone(ZoneId.systemDefault())
                .toInstant());
        // 采集：统计周期内成功成团（status=1）次数 >= times 的用户
        // select 指定单列 + group by + having，避免 SELECT * 在 ONLY_FULL_GROUP_BY 下报错
        List<Object> userIds = groupBuyOrderListDao.selectObjs(
                new LambdaQueryWrapper<GroupBuyOrderListPO>()
                        .select(GroupBuyOrderListPO::getUserId)
                        .eq(GroupBuyOrderListPO::getStatus, 1)
                        .ge(GroupBuyOrderListPO::getStartTime, startTime)
                        .groupBy(GroupBuyOrderListPO::getUserId)
                        .having("COUNT(*) >= {0}", times));
        if (null == userIds || userIds.isEmpty()) {
            return Collections.emptyList();
        }
        return userIds.stream().map(String::valueOf).collect(Collectors.toList());
    }

    @Override
    public void addCrowdTagsTask(String tagId, String batchId) {
        CrowdTagsTaskPO taskPO = new CrowdTagsTaskPO();
        taskPO.setTagId(tagId);
        taskPO.setBatchId(batchId);
        taskPO.setTaskStatus(0);
        crowdTagsTaskDao.insert(taskPO);
    }

    @Override
    public void updateCrowdTagsTaskStatus(String tagId, String batchId, int taskStatus) {
        crowdTagsTaskDao.update(null, Wrappers.<CrowdTagsTaskPO>lambdaUpdate()
                .set(CrowdTagsTaskPO::getTaskStatus, taskStatus)
                .eq(CrowdTagsTaskPO::getTagId, tagId)
                .eq(CrowdTagsTaskPO::getBatchId, batchId));
    }

    @Override
    public void clearCrowdTagsUser(String tagId) {
        crowdTagsDetailDao.delete(new LambdaQueryWrapper<CrowdTagsDetailPO>()
                .eq(CrowdTagsDetailPO::getTagId, tagId));
    }

}
