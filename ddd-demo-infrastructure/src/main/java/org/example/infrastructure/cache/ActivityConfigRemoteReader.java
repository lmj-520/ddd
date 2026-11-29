package org.example.infrastructure.cache;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.infrastructure.redis.IRedisService;
import org.springframework.stereotype.Component;

/**
 * 活动配置的远程（L2 Redis）读取
 *
 * <p>
 * 单独成 bean 的原因：{@code @SentinelResource} 依赖 Spring AOP 代理，
 * 只有跨 bean 调用才会经过代理，同类内部自调用会被直接跳过、注解静默失效。
 * 把「真正会慢的那一跳」单独拆出来，熔断点才能精确落在网络往返上。
 * </p>
 *
 * <p>
 * 为什么熔断点只包住 Redis 而不包住整个缓存读取：
 * 本地缓存命中是微秒级操作，把它算进慢调用统计毫无意义；
 * 而 Redis 抖动时如果连 L1 命中都被牵连，就会出现
 * 「远程读变慢 → 误判慢调用 → 熔断 → 全量流量直查 DB → DB 也被打垮」的雪崩。
 * </p>
 *
 * <p>
 * 降级时返回 {@code null}（视为「远程没有」），由调用方走 DB 兜底并回填本地缓存；
 * 这样熔断期间只有「本地缓存也过期」的那少数请求才会打 DB，而不是每个请求都打。
 * </p>
 */
@Slf4j
@Component
public class ActivityConfigRemoteReader {

    /**
     * L2 Redis key 前缀
     */
    private static final String KEY_PREFIX = "group_buy:activity:config:";

    @Resource
    private IRedisService redisService;

    /**
     * 读活动配置（远程）
     *
     * @param activityId 活动ID
     * @return 远程缓存的活动配置；远程没有或已降级时返回 null
     */
    @SentinelResource(
            value = "activityConfigCache",
            blockHandler = "activityConfigCacheBlockHandler",
            fallback = "activityConfigCacheFallback"
    )
    public GroupBuyActivityDiscountVO read(Long activityId) {
        return redisService.getValue(key(activityId));
    }

    /**
     * 熔断打开时的降级
     *
     * <p>此刻 Redis 正是坏掉的依赖，这里绝不能再访问 Redis，
     * 返回 null 让调用方走 DB 兜底并回填本地缓存。</p>
     */
    public static GroupBuyActivityDiscountVO activityConfigCacheBlockHandler(
            Long activityId, BlockException e) {
        log.warn("活动配置缓存熔断打开，跳过Redis直查DB activityId:{}", activityId);
        return null;
    }

    /**
     * 方法内部抛异常时的降级（Redis 超时、连接失败）
     */
    public static GroupBuyActivityDiscountVO activityConfigCacheFallback(
            Long activityId, Throwable t) {
        log.warn("读取活动配置缓存异常(Redis)，降级查DB activityId:{} cause:{}",
                activityId, t.getMessage());
        return null;
    }

    /**
     * 写活动配置（远程）
     *
     * @param activityId 活动ID
     * @param config     配置
     * @param ttlMillis  过期时间（毫秒）
     */
    public void write(Long activityId, GroupBuyActivityDiscountVO config, long ttlMillis) {
        redisService.setValue(key(activityId), config, ttlMillis);
    }

    /**
     * 删除活动配置（远程）
     */
    public void remove(Long activityId) {
        redisService.remove(key(activityId));
    }

    /**
     * 远程 key
     */
    public static String key(Long activityId) {
        return KEY_PREFIX + activityId;
    }

}
