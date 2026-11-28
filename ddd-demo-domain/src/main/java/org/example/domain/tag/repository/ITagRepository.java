package org.example.domain.tag.repository;

import org.example.domain.tag.model.entity.CrowdTagsEntity;
import org.example.domain.tag.model.entity.CrowdTagsTaskEntity;

import java.util.List;

/**
 * 人群标签仓储接口
 * 领域层只声明"要什么能力"，实现在 infrastructure 层（依赖倒置）
 */
public interface ITagRepository {

    /**
     * 查询人群标签跑批任务（按 标签ID + 批次ID 定位）
     */
    CrowdTagsTaskEntity queryCrowdTagsTaskEntity(String tagId, String batchId);

    /**
     * 查询人群标签定义
     */
    CrowdTagsEntity queryCrowdTagsEntity(String tagId);

    /**
     * 添加用户到人群标签明细（幂等，重复添加不报错）
     */
    void addCrowdTagsUserId(String tagId, String userId);

    /**
     * 更新人群标签统计量
     */
    void updateCrowdTagsStatistics(String tagId, int count);

    /**
     * 采集符合人群特征的用户ID列表
     *
     * @param tagId 人群标签ID
     * @param days  统计周期（天）
     * @param times 拼团次数阈值
     * @return 命中的用户ID列表
     */
    List<String> collectUserIds(String tagId, int days, int times);

    /**
     * 新建人群标签跑批任务记录
     */
    void addCrowdTagsTask(String tagId, String batchId);

    /**
     * 更新人群标签跑批任务状态
     *
     * @param taskStatus 0初始态、1完成、2失败
     */
    void updateCrowdTagsTaskStatus(String tagId, String batchId, int taskStatus);

    /**
     * 清空指定人群标签的历史明细（跑批全量重算前调用）
     */
    void clearCrowdTagsUser(String tagId);

}
