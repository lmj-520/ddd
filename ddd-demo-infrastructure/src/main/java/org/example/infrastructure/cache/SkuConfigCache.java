package org.example.infrastructure.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.SCSkuActivityVO;
import org.example.domain.activity.model.valobj.SkuVO;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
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
        // 原子加载：同一 key 的并发请求只回源一次，避免 TTL 到期瞬间集体穿透打 DB
        return scSkuActivityCache.get(key, k -> {
            SCSkuActivityVO loaded = loader.get();
            // 查不到不缓存，避免把"不存在"固化下来
            return null == loaded ? null : loaded;
        });
    }

    /**
     * 取商品信息
     *
     * @param goodsId 商品ID
     * @param loader  回源加载
     */
    public SkuVO getSku(String goodsId, Supplier<SkuVO> loader) {
        // 原子加载：同一 key 的并发请求只回源一次，避免 TTL 到期瞬间集体穿透打 DB
        return skuCache.get(goodsId, k -> {
            SkuVO loaded = loader.get();
            // 查不到不缓存，避免把"不存在"固化下来
            return null == loaded ? null : loaded;
        });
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
