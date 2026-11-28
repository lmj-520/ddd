package org.example.domain.tag.repository;

import java.util.List;

/**
 * 人群位图仓储接口（领域端口）
 *
 * <p>
 * 领域层只声明"要什么能力"，实现在 infrastructure 层（依赖倒置）。
 * 位图用于海量人群的快速命中：每个用户占 1 bit，下标由 userId 计算得出，
 * O(1) 判断用户是否在人群内，避免每次都查 crowd_tags_detail 明细表。
 * </p>
 */
public interface ICrowdBitmapRepository {

    /**
     * 标记用户命中该人群标签（幂等，重复标记无副作用）
     *
     * @param tagId  人群标签ID
     * @param userId 用户ID
     */
    void markUser(String tagId, String userId);

    /**
     * 批量标记用户命中该人群标签（幂等）
     *
     * <p>
     * 一次网络往返写入全部下标，避免人数多时逐个标记的往返开销。
     * </p>
     *
     * @param tagId   人群标签ID
     * @param userIds 用户ID列表
     */
    void markUsers(String tagId, List<String> userIds);

    /**
     * 判断用户是否命中该人群标签
     *
     * @param tagId  人群标签ID
     * @param userId 用户ID
     * @return true=命中人群
     */
    boolean isInCrowd(String tagId, String userId);

    /**
     * 判断该人群标签的位图是否已建立
     *
     * <p>
     * 用于区分"人群还没跑批"与"用户不在人群内"两种情况。
     * </p>
     *
     * @param tagId 人群标签ID
     */
    boolean exists(String tagId);

    /**
     * 清空该人群标签的位图（跑批全量重算前调用）
     *
     * @param tagId 人群标签ID
     */
    void clearCrowd(String tagId);

    /**
     * 统计该人群标签的命中人数
     *
     * @param tagId 人群标签ID
     */
    long countCrowd(String tagId);

}
