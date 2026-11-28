package org.example.domain.tag.service;

/**
 * 人群标签领域服务接口
 */
public interface ITagService {

    /**
     * 执行人群标签批次任务（跑批：采集人群 -> 写入明细 -> 更新统计量）
     *
     * @param tagId   人群标签ID
     * @param batchId 批次ID
     */
    void execTagBatchJob(String tagId, String batchId);

}
