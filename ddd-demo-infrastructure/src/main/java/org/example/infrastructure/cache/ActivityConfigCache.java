package org.example.infrastructure.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.model.valobj.GroupBuyDiscount;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 活动+折扣配置缓存（两级）
 *
 * <p>L1 本地缓存（Caffeine，进程内，0 次网络往返）→ L2 Redis 缓存（1 次往返）→ DB（兜底）。</p>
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
 *
 * <p><b>并发设计</b>：L1 用 Caffeine 的 {@code get(key, loader)} 原子加载，
 * 同一 key 的并发请求只会真正回源一次（其余等待同一结果），
 * 避免 TTL 到期瞬间几十个线程同时穿透到 Redis/DB 把下游打垮（缓存击穿）。
 * 熔断降级走的也是这条路径，回源结果同样会回填 L1，
 * 因此熔断期间只有「本地缓存也过期」的少数请求会打 DB，而不是每个请求都打。
 * </p>
 */
@Slf4j
@Component
public class ActivityConfigCache {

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
    private ActivityConfigRemoteReader remoteReader;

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
     * 【熔断点】远程 Redis 读取由 {@link ActivityConfigRemoteReader#read(Long)} 承担，
     * 熔断只作用于那一跳；本地缓存命中不受影响。
     * </p>
     */
    public GroupBuyActivityDiscountVO get(Long activityId, Supplier<GroupBuyActivityDiscountVO> loader) {
        if (null == activityId) {
            return null;
        }
        // L1 原子加载：同一 key 的并发请求只回源一次，避免缓存击穿
        GroupBuyActivityDiscountVO value = localCache.get(activityId, key -> loadWithRemote(key, loader));
        return copy(value);
    }

    /**
     * 回源：先 L2 Redis，再 DB
     *
     * <p>远程读失败或被熔断时返回 null，继续走 DB 兜底。</p>
     */
    private GroupBuyActivityDiscountVO loadWithRemote(Long activityId,
            Supplier<GroupBuyActivityDiscountVO> loader) {
        // L2：Redis 缓存，1 次往返（熔断点在 remoteReader 内部）
        GroupBuyActivityDiscountVO remote = readRemote(activityId);
        if (null != remote) {
            return remote;
        }
        // DB 兜底：查库并回填两级缓存
        GroupBuyActivityDiscountVO loaded = loader.get();
        if (null == loaded) {
            // 查不到不缓存，避免把"不存在"固化下来
            return null;
        }
        writeRemote(activityId, loaded);
        return loaded;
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
            remoteReader.remove(activityId);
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
     *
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
            return remoteReader.read(activityId);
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
            remoteReader.write(activityId, config, REMOTE_TTL_MILLIS);
        } catch (Exception e) {
            // 写缓存失败不影响本次业务结果，只是下次还要回源
            log.warn("写入活动配置缓存失败(Redis) activityId:{}", activityId, e);
        }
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
