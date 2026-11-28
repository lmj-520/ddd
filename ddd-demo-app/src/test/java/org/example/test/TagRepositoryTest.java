package org.example.test;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.tag.model.entity.CrowdTagsEntity;
import org.example.domain.tag.model.entity.CrowdTagsTaskEntity;
import org.example.domain.tag.repository.ITagRepository;
import org.example.infrastructure.persistent.dao.ICrowdTagsDetailDao;
import org.example.infrastructure.persistent.dao.ICrowdTagsTaskDao;
import org.example.infrastructure.persistent.po.CrowdTagsDetailPO;
import org.example.infrastructure.persistent.po.CrowdTagsTaskPO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 人群标签仓储测试
 * 覆盖：标签定义查询 / 明细幂等写入 / 统计量更新 / 人群命中判断 / 跑批任务查询
 */
@Slf4j
@SpringBootTest
public class TagRepositoryTest {

    private static final String TAG_ID = "tag001";
    private static final String BATCH_ID = "batch001";

    @Resource
    private ITagRepository tagRepository;

    @Resource
    private IActivityRepository activityRepository;

    @Resource
    private ICrowdTagsDetailDao crowdTagsDetailDao;

    @Resource
    private ICrowdTagsTaskDao crowdTagsTaskDao;

    @Test
    public void test_queryCrowdTagsEntity() {
        CrowdTagsEntity entity = tagRepository.queryCrowdTagsEntity(TAG_ID);
        Assertions.assertNotNull(entity);
        Assertions.assertEquals(TAG_ID, entity.getTagId());
        Assertions.assertNotNull(entity.getStatistics());
        log.info("人群标签定义：{}，统计量：{}", entity.getTagName(), entity.getStatistics());
    }

    @Test
    public void test_addCrowdTagsUserId_idempotent() {
        Long before = crowdTagsDetailDao.selectCount(new LambdaQueryWrapper<CrowdTagsDetailPO>()
                .eq(CrowdTagsDetailPO::getTagId, TAG_ID)
                .eq(CrowdTagsDetailPO::getUserId, "user001"));
        // user001 已在明细中，重复添加应被唯一索引拦下并幂等忽略
        tagRepository.addCrowdTagsUserId(TAG_ID, "user001");
        Long after = crowdTagsDetailDao.selectCount(new LambdaQueryWrapper<CrowdTagsDetailPO>()
                .eq(CrowdTagsDetailPO::getTagId, TAG_ID)
                .eq(CrowdTagsDetailPO::getUserId, "user001"));
        Assertions.assertEquals(before, after);
        log.info("重复添加用户明细被幂等忽略，明细数：{} -> {}", before, after);
    }

    @Test
    public void test_updateCrowdTagsStatistics() {
        CrowdTagsEntity entity = tagRepository.queryCrowdTagsEntity(TAG_ID);
        int origin = entity.getStatistics();
        // 覆盖语义：直接设置为目标值
        tagRepository.updateCrowdTagsStatistics(TAG_ID, 2);
        Assertions.assertEquals(2, tagRepository.queryCrowdTagsEntity(TAG_ID).getStatistics().intValue());
        // 还原，把数据改回原样
        tagRepository.updateCrowdTagsStatistics(TAG_ID, origin);
        Assertions.assertEquals(origin, tagRepository.queryCrowdTagsEntity(TAG_ID).getStatistics().intValue());
        log.info("统计量覆盖更新并还原成功：{} -> {}", origin, origin);
    }

    @Test
    public void test_isTagCrowdRange() {
        Assertions.assertTrue(activityRepository.isTagCrowdRange(TAG_ID, "user001"));
        Assertions.assertFalse(activityRepository.isTagCrowdRange(TAG_ID, "user_not_exist"));
        Assertions.assertFalse(activityRepository.isTagCrowdRange(TAG_ID, null));
        log.info("人群命中判断正常：user001 命中，不存在的用户不命中");
    }

    @Test
    public void test_queryCrowdTagsTaskEntity() {
        // 先造一条跑批任务记录
        CrowdTagsTaskPO taskPO = new CrowdTagsTaskPO();
        taskPO.setTagId(TAG_ID);
        taskPO.setBatchId(BATCH_ID);
        taskPO.setTaskStatus(0);
        crowdTagsTaskDao.insert(taskPO);
        try {
            CrowdTagsTaskEntity entity = tagRepository.queryCrowdTagsTaskEntity(TAG_ID, BATCH_ID);
            Assertions.assertNotNull(entity);
            Assertions.assertEquals(TAG_ID, entity.getTagId());
            Assertions.assertEquals(BATCH_ID, entity.getBatchId());
            log.info("跑批任务查询成功：{}，状态：{}", entity.getBatchId(), entity.getTaskStatus());
        } finally {
            crowdTagsTaskDao.delete(new LambdaQueryWrapper<CrowdTagsTaskPO>()
                    .eq(CrowdTagsTaskPO::getTagId, TAG_ID)
                    .eq(CrowdTagsTaskPO::getBatchId, BATCH_ID));
        }
    }

}
