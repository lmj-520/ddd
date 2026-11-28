package org.example.infrastructure.redis;

/**
 * 团队库存 Redis Key 生成规范
 * <p>
 * 拼团库存占位用到的 key 都按 {@code 前缀:活动ID:团ID} 隔离，不同团之间互不干扰。
 * </p>
 * <table border="1">
 *     <tr><th>Key</th><th>含义</th></tr>
 *     <tr><td>group_buy:team:cnt:{activityId}:{teamId}</td><td>占用计数，初值 1（团主已占），失败可退号，与数据库 lock_count 对齐</td></tr>
 *     <tr><td>group_buy:team:target:{activityId}:{teamId}</td><td>团的人数上限，开团时写入</td></tr>
 * </table>
 * <p>
 * 只保留两个 key：占用计数与人数上限。原先的「票号发号器 + 分段独占锁」已废弃 ——
 * 票号单调不复用，段锁 key 每次必然全新，获取必然成功，拦不下任何请求，
 * 真正的并发裁决在数据库的条件更新（{@code lock_count < target_count}）。
 * </p>
 * <p>
 * 占用流程由 Lua 一次性完成（读上限 → 加计数 → 判满 → 必要时退号），
 * 两个 key 必须落在同一个 slot，集群模式下需用 hash tag 保证同槽。
 * </p>
 */
public final class TeamStockRedisKey {

    /** 占用计数 key 前缀 */
    private static final String CNT_PREFIX = "group_buy:team:cnt:";

    /** 人数上限 key 前缀 */
    private static final String TARGET_PREFIX = "group_buy:team:target:";

    private TeamStockRedisKey() {
    }

    /**
     * 占用计数 key（可退号，与数据库 lock_count 对齐）
     */
    public static String cntKey(Long activityId, String teamId) {
        return CNT_PREFIX + activityId + ":" + teamId;
    }

    /**
     * 团人数上限 key
     */
    public static String targetKey(Long activityId, String teamId) {
        return TARGET_PREFIX + activityId + ":" + teamId;
    }

}
