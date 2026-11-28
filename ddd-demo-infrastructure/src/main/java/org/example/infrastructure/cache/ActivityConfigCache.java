package org.example.infrastructure.cache;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.example.infrastructure.redis.IRedisService;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 活动+折扣配置缓存（两级）
 *
 * <p>L1 本地缓存（Caffeine，进程内，0 次网络往返）→ L2 Redis 缓存（1 次往返）→ DB（兜底）。
 * </p>
 *
 * <p>为什么要有 L1：DB 部署到远程机房后，2 次 DB 查询就是 2 次网络往返；
 * L1 命中是 0 次往返，是唯一能把配置查询成本降到 0 的手段。
 * L2 只在 L1 失效（默认 60 秒）后才访问，此时一次往返换来的是"少一次 DB 查询"。
 * </p>
 *
 * <p>缓存的是<b>配置</b>不是<b>用户结果</b>：key 只有 activityId，所有用户共享同一份；
 * 折扣金额按原价现算（算式在折扣策略里），人群判断另走位图，都不受本缓存影响。
 * </p>
 *
 * <p>一致性：L1 60 秒、L2 10 分钟 TTL。改活动配置后需要调用 {@link #evict(Long)} 立即生效，
 * 否则最长 10 分钟后才自然刷新。
 * </p>
 */
@Slf4j
@Component
public class ActivityConfigCache {

    /**
     * L2 Redis key 前缀
     */
    private static final String KEY_PREFIX = "group_buy:activity:config:";

    /**
     * L1 本地缓存过期时间（秒）
     */
    private static final long LOCAL_TTL_SECONDS = 60L;

    /**
     * L1 本地缓存最大条目数
     */
    private static final long LOCAL_MAX_SIZE = 1000L;

    /**
     * L2 Redis 缓存过期时间（毫秒）
     */
    private static final long REMOTE_TTL_MILLIS = 10 * 60 * 1000L;

    @Resource
    private IRedisService redisService;

    /**
     * L1 本地缓存
     */
    private final Cache<Long, GroupBuyActivityDiscountVO> localCache = Caffeine.newBuilder()
            .expireAfterWrite(LOCAL_TTL_SECONDS, TimeUnit.SECONDS)
            .maximumSize(LOCAL_MAX_SIZE)
            .build();

    /**
     * 取活动配置（含折扣）
     *
     * <p>
     * 【熔断点】全链路最慢的一跳（远程 Redis）。
     * Redis 变慢时线程被迅速占满，熔断打开后直接绕过 Redis 查 DB。
     * </p>
     */
    @SentinelResource(
            value = "activityConfigCache",
            blockHandler = "activityConfigCacheBlockHandler",
            fallback = "activityConfigCacheFallback"
    )
    public GroupBuyActivityDiscountVO get(Long activityId, Supplier<GroupBuyActivityDiscountVO> loader) {
        // L1：本地缓存，0 次网络往返
        GroupBuyActivityDiscountVO local = localCache.getIfPresent(activityId);
        if (null != local) {
            return copy(local);
        }

        // L2：Redis 缓存，1 次往返
        GroupBuyActivityDiscountVO remote = readRemote(activityId);
        if (null != remote) {
            localCache.put(activityId, remote);
            return copy(remote);
        }

        // DB 兜底：查库并回填两级缓存
        GroupBuyActivityDiscountVO loaded = loader.get();
        if (null == loaded) {
            // 查不到不缓存，避免把"不存在"固化下来
            return null;
        }
        localCache.put(activityId, loaded);
        writeRemote(activityId, loaded);
        return copy(loaded);
    }

    /**
     * 熔断打开时的降级
     *
     * <p>此刻 Redis 正是坏掉的依赖，这里绝不能再访问 Redis，用 loader 回源查 DB。</p>
     */
    public static GroupBuyActivityDiscountVO activityConfigCacheBlockHandler(
            Long activityId, Supplier<GroupBuyActivityDiscountVO> loader, BlockException e) {
        log.warn("活动配置缓存熔断打开，降级直查DB activityId:{}", activityId);
        return loader.get();
    }

    /**
     * 方法内部抛异常时的降级（Redis 超时、连接失败）
     */
    public static GroupBuyActivityDiscountVO activityConfigCacheFallback(
            Long activityId, Supplier<GroupBuyActivityDiscountVO> loader, Throwable t) {
        log.warn("活动配置缓存读取异常，降级直查DB activityId:{} cause:{}",
                activityId, t.getMessage());
        return loader.get();
    }

    /**
     * 失效指定活动的配置缓存（L1 + L2）
     * <p>
     * 活动/折扣配置变更后调用，保证立即生效。
     * </p>
     *
     * @param activityId 活动ID
     */
    public void evict(Long activityId) {
        if (null == activityId) {
            return;
        }
        evictLocal(activityId);
        try {
            redisService.remove(key(activityId));
        } catch (Exception e) {
            // Redis 不可用时只清本地缓存即可，DB 兜底不会出错
            log.warn("失效活动配置缓存失败(Redis) activityId:{}", activityId, e);
        }
    }

    /**
     * 只失效本实例的 L1 本地缓存
     * <p>
     * 收到"配置变更"广播时调用：只清自己这一份，绝不转发，
     * 否则 A 发 → B 收 → B 发 → C 收 …… 会变成无限广播风暴。
     * </p>
     * <p>
     * 其他实例的 L2（Redis）由发起变更的实例统一删除，这里不重复处理。
     * </p>
     *
     * @param activityId 活动ID
     */
    public void evictLocal(Long activityId) {
        if (null == activityId) {
            return;
        }
        localCache.invalidate(activityId);
    }

    /**
     * 读 L2 Redis 缓存
     */
    private GroupBuyActivityDiscountVO readRemote(Long activityId) {
        try {
            return redisService.getValue(key(activityId));
        } catch (Exception e) {
            // Redis 不可用 → 降级走 DB，不阻断业务
            log.warn("读取活动配置缓存失败(Redis)，降级查库 activityId:{}", activityId, e);
            return null;
        }
    }

    /**
     * 写 L2 Redis 缓存
     */
    private void writeRemote(Long activityId, GroupBuyActivityDiscountVO config) {
        try {
            redisService.setValue(key(activityId), config, REMOTE_TTL_MILLIS);
        } catch (Exception e) {
            // 写缓存失败不影响本次业务结果，只是下次还要回源
            log.warn("写入活动配置缓存失败(Redis) activityId:{}", activityId, e);
        }
    }

    private String key(Long activityId) {
        return KEY_PREFIX + activityId;
    }

    /**
     * 拷贝一份独立实例返回
     * <p>
     * 缓存对象跨请求共享，而 VO 是可变对象（@Data），被某个请求改了会污染整个缓存。
     * 这里每次返回副本，避免这个隐患；Date 也要克隆，否则仍共享引用。
     * </p>
     */
    private GroupBuyActivityDiscountVO copy(GroupBuyActivityDiscountVO source) {
        if (null == source) {
            return null;
        }
        GroupBuyActivityDiscountVO target = new GroupBuyActivityDiscountVO();
        BeanUtils.copyProperties(source, target);
        GroupBuyDiscount discount = source.getGroupBuyDiscount();
        if (null != discount) {
            GroupBuyDiscount discountCopy = new GroupBuyDiscount();
            BeanUtils.copyProperties(discount, discountCopy);
            target.setGroupBuyDiscount(discountCopy);
        }
        if (null != source.getStartTime()) {
            target.setStartTime(new Date(source.getStartTime().getTime()));
        }
        if (null != source.getEndTime()) {
            target.setEndTime(new Date(source.getEndTime().getTime()));
        }
        return target;
    }

}
