package org.example.test;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * L1 本地缓存（Caffeine）行为单测。
 * <p>
 * 不依赖 Spring 容器 / Redis，只验证 Caffeine 替换 Guava 后的核心语义没变：
 * 命中、过期、主动失效。
 * </p>
 */
public class LocalCacheCaffeineTest {

    @Test
    public void test_cache_hit() {
        Cache<Long, String> cache = Caffeine.newBuilder()
                .expireAfterWrite(60, TimeUnit.SECONDS)
                .maximumSize(1000)
                .build();

        cache.put(1L, "config");
        assertEquals("config", cache.getIfPresent(1L));
    }

    @Test
    public void test_cache_miss_returns_null() {
        Cache<Long, String> cache = Caffeine.newBuilder()
                .expireAfterWrite(60, TimeUnit.SECONDS)
                .build();

        assertNull(cache.getIfPresent(999L));
    }

    @Test
    public void test_evict_by_key() {
        Cache<Long, String> cache = Caffeine.newBuilder()
                .expireAfterWrite(60, TimeUnit.SECONDS)
                .build();

        cache.put(1L, "config");
        assertNotNull(cache.getIfPresent(1L));

        cache.invalidate(1L);
        assertNull(cache.getIfPresent(1L));
    }

    @Test
    public void test_expire_after_write() throws InterruptedException {
        Cache<Long, String> cache = Caffeine.newBuilder()
                .expireAfterWrite(200, TimeUnit.MILLISECONDS)
                .build();

        cache.put(1L, "config");
        assertNotNull(cache.getIfPresent(1L));

        Thread.sleep(400);
        assertNull(cache.getIfPresent(1L), "超过 expireAfterWrite 时间后应当过期");
    }

    @Test
    public void test_invalidate_all() {
        Cache<Long, String> cache = Caffeine.newBuilder()
                .expireAfterWrite(60, TimeUnit.SECONDS)
                .build();

        cache.put(1L, "a");
        cache.put(2L, "b");

        cache.invalidateAll();
        assertNull(cache.getIfPresent(1L));
        assertNull(cache.getIfPresent(2L));
    }
}
