package org.example.domain.tag.service;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.tag.model.entity.CrowdTagsTaskEntity;
import org.example.domain.tag.repository.ICrowdBitmapRepository;
import org.example.domain.tag.repository.ITagRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 人群标签领域服务实现
 */
@Slf4j
@Service
public class TagService implements ITagService {

    /** 人群统计周期（天）：最近 7 天 */
    private static final int TAG_STAT_DAYS = 7;

    /** 人群统计阈值（次）：成功成团 3 次及以上 */
    private static final int TAG_STAT_TIMES = 3;

    /** 任务状态：初始态 */
    private static final int TASK_STATUS_INIT = 0;

    /** 任务状态：执行完成 */
    private static final int TASK_STATUS_SUCCESS = 1;

    /** 任务状态：执行失败 */
    private static final int TASK_STATUS_FAIL = 2;

    @Resource
    private ITagRepository repository;

    /**
     * 人群位图端口（实现落在 infrastructure 层，领域层只面向接口编程）
     */
    @Resource
    private ICrowdBitmapRepository crowdBitmapRepository;

    @Override
    public void execTagBatchJob(String tagId, String batchId) {
        log.info("人群标签批次任务开始。tagId:{}，batchId:{}", tagId, batchId);
        try {
            // 1. 幂等校验：同批次已完成则直接跳过；失败的任务允许重跑
            CrowdTagsTaskEntity taskEntity = repository.queryCrowdTagsTaskEntity(tagId, batchId);
            if (null != taskEntity && Integer.valueOf(TASK_STATUS_SUCCESS).equals(taskEntity.getTaskStatus())) {
                log.info("该批次任务已完成，跳过。tagId:{}，batchId:{}", tagId, batchId);
                return;
            }
            if (null == taskEntity) {
                repository.addCrowdTagsTask(tagId, batchId);
            }

            // 2. 清空历史明细 —— 本规则是"全量重算"，上一批的人这批可能已不合格
            repository.clearCrowdTagsUser(tagId);
            // 位图同步清空：明细与位图必须同时重建，否则位图里会残留上一批已不合格的用户
            crowdBitmapRepository.clearCrowd(tagId);

            // 3. 采集用户：最近 7 天成功成团 3 次及以上
            List<String> userIds = repository.collectUserIds(tagId, TAG_STAT_DAYS, TAG_STAT_TIMES);
            log.info("人群采集完成。tagId:{}，统计周期：{}天，次数阈值：{}，命中用户数：{}",
                    tagId, TAG_STAT_DAYS, TAG_STAT_TIMES, userIds.size());

            // 4. 写入人群明细
            for (String userId : userIds) {
                repository.addCrowdTagsUserId(tagId, userId);
            }
            // 同步写入位图（位图供活动侧 O(1) 判断命中）
            crowdBitmapRepository.markUsers(tagId, userIds);

            // 5. 更新人群标签统计量（全量覆盖）
            repository.updateCrowdTagsStatistics(tagId, userIds.size());

            // 6. 任务置完成
            repository.updateCrowdTagsTaskStatus(tagId, batchId, TASK_STATUS_SUCCESS);
            log.info("人群标签批次任务完成。tagId:{}，batchId:{}，写入明细：{}条",
                    tagId, batchId, userIds.size());
        } catch (Exception e) {
            log.error("人群标签批次任务失败。tagId:{}，batchId:{}", tagId, batchId, e);
            repository.updateCrowdTagsTaskStatus(tagId, batchId, TASK_STATUS_FAIL);
        }
    }

}
