package org.example.infrastructure.redis;

import jakarta.annotation.Resource;
import org.example.domain.tag.repository.ICrowdBitmapRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 人群位图仓储实现（Redis / Redisson Bitmap）
 *
 * <p>
 * 领域端口 ICrowdBitmapRepository 的基础设施实现：把"人群命中"这件事
 * 落到 Redis 位图上，O(1) 判断用户是否在人群内，替代每次查明细表。
 * </p>
 *
 * <p>
 * 位图下标由 userId 经 MD5 取模算出（见 IRedisService#getIndexFromUserId），
 * 同一 userId 在任何系统算出的下标一致，可多系统共用同一份位图。
 * </p>
 */
@Repository
public class CrowdBitmapRepository implements ICrowdBitmapRepository {

    /** 位图 key 前缀，避免与其它 Redis key 冲突 */
    private static final String BITMAP_KEY_PREFIX = "crowd_tags_bitmap:";

    @Resource
    private IRedisService redisService;

    @Override
    public void markUser(String tagId, String userId) {
        // 置 1 表示命中，重复置 1 无副作用（幂等）
        redisService.setBit(buildKey(tagId), redisService.getIndexFromUserId(userId), true);
    }

    @Override
    public void markUsers(String tagId, List<String> userIds) {
        if (null == userIds || userIds.isEmpty()) {
            return;
        }
        long[] indexes = userIds.stream()
                .mapToLong(redisService::getIndexFromUserId)
                .toArray();
        // 一次 BITFIELD 往返写入全部下标
        redisService.setBits(buildKey(tagId), indexes);
    }

    @Override
    public boolean isInCrowd(String tagId, String userId) {
        return redisService.getBit(buildKey(tagId), redisService.getIndexFromUserId(userId));
    }

    @Override
    public boolean exists(String tagId) {
        return redisService.bitExists(buildKey(tagId));
    }

    @Override
    public void clearCrowd(String tagId) {
        redisService.remove(buildKey(tagId));
    }

    @Override
    public long countCrowd(String tagId) {
        return redisService.bitCount(buildKey(tagId));
    }

    private String buildKey(String tagId) {
        return BITMAP_KEY_PREFIX + tagId;
    }

}
