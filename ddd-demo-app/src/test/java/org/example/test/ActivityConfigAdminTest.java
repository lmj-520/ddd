package org.example.test;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.service.admin.IActivityConfigAdminService;
import org.example.infrastructure.cache.ActivityConfigCache;
import org.example.infrastructure.redis.IRedisService;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Date;

/**
 * 活动配置管理端测试
 * <p>
 * 覆盖：乐观锁冲突、参数校验、修改配置后缓存立即失效。
 * </p>
 */
@Slf4j
@SpringBootTest
@DisplayName("活动配置管理端测试")
public class ActivityConfigAdminTest {

    private static final Long ACTIVITY_ID = 100123L;

    private static final String REDIS_KEY = "group_buy:activity:config:" + ACTIVITY_ID;

    @Resource
    private IActivityConfigAdminService activityConfigAdminService;

    @Resource
    private IActivityRepository activityRepository;

    @Resource
    private ActivityConfigCache activityConfigCache;

    @Resource
    private IRedisService redisService;

    @BeforeEach
    public void cleanCache() {
        activityConfigCache.evict(ACTIVITY_ID);
    }

    @Test
    @DisplayName("修改配置：真值落库 + 本地缓存立即失效 + 广播")
    public void test_update_config_and_evict_cache() {
        // 1. 预热缓存：读一次配置写入 L1/L2
        activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID);
        Assertions.assertTrue(redisService.isExists(REDIS_KEY), "预热后 L2 应存在");

        ActivityConfigResponseDTO origin = activityConfigAdminService.queryActivityConfig(ACTIVITY_ID);
        Assertions.assertNotNull(origin, "活动配置应存在");
        Integer originTarget = origin.getTarget();

        ActivityConfigUpdateDTO updateDTO = new ActivityConfigUpdateDTO();
        updateDTO.setActivityId(ACTIVITY_ID);
        updateDTO.setActivityName(origin.getActivityName());
        updateDTO.setStartTime(origin.getStartTime());
        updateDTO.setEndTime(origin.getEndTime());
        updateDTO.setTarget(originTarget + 1);
        updateDTO.setValidTime(origin.getValidTime());
        updateDTO.setTakeLimitCount(origin.getTakeLimitCount());
        updateDTO.setStatus(origin.getStatus());
        updateDTO.setTagId(origin.getTagId());
        updateDTO.setTagScope(origin.getTagScope());
        updateDTO.setUpdateTime(origin.getUpdateTime());

        try {
            // 2. 修改配置 → 真值落库 + 缓存失效
            ActivityConfigResponseDTO updated = activityConfigAdminService.updateActivityConfig(updateDTO);
            Assertions.assertEquals(originTarget + 1, updated.getTarget(), "返回的配置应是新值");

            ActivityConfigResponseDTO inDb = activityConfigAdminService.queryActivityConfig(ACTIVITY_ID);
            Assertions.assertEquals(originTarget + 1, inDb.getTarget(), "数据库应已更新");

            Assertions.assertFalse(redisService.isExists(REDIS_KEY), "L2 Redis 缓存应已失效");

            // 3. 走缓存的读链路，应立即拿到新值（说明 L1 也清了）
            Assertions.assertEquals(originTarget + 1,
                    activityRepository.queryGroupBuyActivityDiscountVO(ACTIVITY_ID).getTarget(),
                    "缓存失效后读链路应拿到新配置");
        } finally {
            // 恢复原配置
            ActivityConfigResponseDTO current = activityConfigAdminService.queryActivityConfig(ACTIVITY_ID);
            ActivityConfigUpdateDTO restore = new ActivityConfigUpdateDTO();
            restore.setActivityId(ACTIVITY_ID);
            restore.setActivityName(current.getActivityName());
            restore.setStartTime(current.getStartTime());
            restore.setEndTime(current.getEndTime());
            restore.setTarget(originTarget);
            restore.setValidTime(current.getValidTime());
            restore.setTakeLimitCount(current.getTakeLimitCount());
            restore.setStatus(current.getStatus());
            restore.setTagId(current.getTagId());
            restore.setTagScope(current.getTagScope());
            restore.setUpdateTime(current.getUpdateTime());
            activityConfigAdminService.updateActivityConfig(restore);
            activityConfigCache.evict(ACTIVITY_ID);
        }
    }

    @Test
    @DisplayName("乐观锁：版本令牌不匹配时判定为冲突")
    public void test_optimistic_lock_conflict() {
        ActivityConfigResponseDTO origin = activityConfigAdminService.queryActivityConfig(ACTIVITY_ID);
        Assertions.assertNotNull(origin, "活动配置应存在");

        ActivityConfigUpdateDTO updateDTO = new ActivityConfigUpdateDTO();
        updateDTO.setActivityId(ACTIVITY_ID);
        updateDTO.setActivityName(origin.getActivityName());
        updateDTO.setStartTime(origin.getStartTime());
        updateDTO.setEndTime(origin.getEndTime());
        updateDTO.setTarget(origin.getTarget());
        updateDTO.setValidTime(origin.getValidTime());
        updateDTO.setTakeLimitCount(origin.getTakeLimitCount());
        updateDTO.setStatus(origin.getStatus());
        // 伪造一个"过期"的版本令牌：相当于别人已经改过配置
        updateDTO.setUpdateTime(new Date(1577836800000L));

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> activityConfigAdminService.updateActivityConfig(updateDTO));
        Assertions.assertEquals(ResponseCode.E0111.getCode(), exception.getCode(), "应返回配置冲突");
    }

    @Test
    @DisplayName("参数校验：成团人数非法 / 缺少版本令牌")
    public void test_param_validation() {
        ActivityConfigResponseDTO origin = activityConfigAdminService.queryActivityConfig(ACTIVITY_ID);

        ActivityConfigUpdateDTO badTarget = new ActivityConfigUpdateDTO();
        badTarget.setActivityId(ACTIVITY_ID);
        badTarget.setTarget(0);
        badTarget.setValidTime(60);
        badTarget.setStatus(1);
        badTarget.setStartTime(origin.getStartTime());
        badTarget.setEndTime(origin.getEndTime());
        badTarget.setUpdateTime(origin.getUpdateTime());
        AppException e1 = Assertions.assertThrows(AppException.class,
                () -> activityConfigAdminService.updateActivityConfig(badTarget));
        Assertions.assertEquals(ResponseCode.E0112.getCode(), e1.getCode(), "应返回参数校验失败");

        ActivityConfigUpdateDTO noToken = new ActivityConfigUpdateDTO();
        noToken.setActivityId(ACTIVITY_ID);
        noToken.setTarget(3);
        noToken.setValidTime(60);
        noToken.setStatus(1);
        noToken.setStartTime(origin.getStartTime());
        noToken.setEndTime(origin.getEndTime());
        AppException e2 = Assertions.assertThrows(AppException.class,
                () -> activityConfigAdminService.updateActivityConfig(noToken));
        Assertions.assertEquals(ResponseCode.E0112.getCode(), e2.getCode(), "缺少版本令牌应校验失败");
    }

}
