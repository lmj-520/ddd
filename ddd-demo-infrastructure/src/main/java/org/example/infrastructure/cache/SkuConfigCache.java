package org.example.infrastructure.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.SCSkuActivityVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 商品配置缓存（本地一级）
 *
 * <p>缓存两张"几乎不变"的表：
 * <ul>
 *   <li>{@code sc_sku_activity}：渠道+渠道+商品 → 活动ID 的投放关系，运营配置，变更以天计</li>
 *   <li>{@code sku}：商品基础信息（原价等），变更以天计</li>
 * </ul>
 * </p>
 *
 * <p>为什么不用 L2 Redis：这两张表每次试算都读，而 Redis 跨主机部署时一次往返就是一次网络延迟；
 * 它们又是"读多写极少"的数据，用进程内 L1 直接把成本降到 0 往返最划算。
 * 变更时由运营动作显式 {@link #evict} 失效，最长 TTL 到期也会自然刷新。
 * </p>
 *
 * <p>与 {@link ActivityConfigCache} 的区别：那个缓存的是"活动+折扣"，属于可变更的运营配置，
 * 需要 L2 Redis 做跨实例共享；这里缓存的是准静态字典数据，一份进程内副本即可。
 * </p>
 *
 * <p><b>并发设计</b>：回源时用「按 key 的锁 + 有上限的等待」做 single-flight，
 * 避免 TTL 到期瞬间几十个线程一起穿透打 DB；同时等待有上限，
 * 不会因为某个慢查询把全部请求拖住。
 * </p>
 */
@Slf4j
@Component
public class SkuConfigCache {

    /**
     * L1 TTL（秒）：商品与投放关系的变更频率远低于读频率，放长一点
     */
    private static final long LOCAL_TTL_SECONDS = 300L;

    private static final long LOCAL_MAX_SIZE = 5000L;

    /**
     * 回源等待上限（毫秒）
     */
    private static final long LOAD_WAIT_MILLIS = 200L;

    /**
     * 渠道商品投放关系：key = source:channel:goodsId
     */
    private final Cache<String, SCSkuActivityVO> scSkuActivityCache = Caffeine.newBuilder()
            .expireAfterWrite(LOCAL_TTL_SECONDS, TimeUnit.SECONDS)
            .maximumSize(LOCAL_MAX_SIZE)
            .build();

    /**
     * 商品信息：key = goodsId
     */
    private final Cache<String, SkuVO> skuCache = Caffeine.newBuilder()
            .expireAfterWrite(LOCAL_TTL_SECONDS, TimeUnit.SECONDS)
            .maximumSize(LOCAL_MAX_SIZE)
            .build();

    /**
     * 回源锁：按 key 加锁，保证同一 key 同时只有一个线程在回源
     */
    private final ConcurrentHashMap<String, ReentrantLock> loadLocks = new ConcurrentHashMap<>();

    /**
     * 取渠道商品投放关系
     *
     * @param source  来源端
     * @param channel 推广渠道
     * @param goodsId 商品ID
     * @param loader  回源加载
     */
    public SCSkuActivityVO getSCSkuActivity(String source, String channel, String goodsId,
                                             Supplier<SCSkuActivityVO> loader) {
        String key = source + ":" + channel + ":" + goodsId;
        SCSkuActivityVO cached = scSkuActivityCache.getIfPresent(key);
        if (null != cached) {
            return cached;
        }
        return loadSingleFlight(key, scSkuActivityCache, loader);
    }

    /**
     * 取商品信息
     *
     * @param goodsId 商品ID
     * @param loader  回源加载
     */
    public SkuVO getSku(String goodsId, Supplier<SkuVO> loader) {
        SkuVO cached = skuCache.getIfPresent(goodsId);
        if (null != cached) {
            return cached;
        }
        return loadSingleFlight(goodsId, skuCache, loader);
    }

    /**
     * single-flight 回源
     *
     * <p>第一个到达的线程负责回源并回填缓存；其余线程最多等 {@link #LOAD_WAIT_MILLIS}，
     * 等不到就自己回源（宁可重复查询，也不被拖死）。</p>
     */
    private <T> T loadSingleFlight(String key, Cache<String, T> cache, Supplier<T> loader) {
        ReentrantLock lock = loadLocks.computeIfAbsent(key, k -> new ReentrantLock());
        boolean locked = false;
        try {
            locked = lock.tryLock(LOAD_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (locked) {
                // 双重检查：等锁期间可能已被别人回填
                T cached = cache.getIfPresent(key);
                if (null != cached) {
                    return cached;
                }
            }
            T loaded = loader.get();
            // 查不到不缓存，避免把"不存在"固化下来
            if (null != loaded) {
                cache.put(key, loaded);
            }
            return loaded;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return loader.get();
        } finally {
            if (locked) {
                lock.unlock();
            }
            if (!lock.hasQueuedThreads()) {
                loadLocks.remove(key, lock);
            }
        }
    }

    /**
     * 失效商品缓存（商品信息变更后调用）
     */
    public void evictSku(String goodsId) {
        if (null != goodsId) {
            skuCache.invalidate(goodsId);
        }
    }

    /**
     * 失效投放关系缓存（投放关系变更后调用）
     */
    public void evictSCSkuActivity(String source, String channel, String goodsId) {
        if (null != source && null != channel && null != goodsId) {
            scSkuActivityCache.invalidate(source + ":" + channel + ":" + goodsId);
        }
    }
}
