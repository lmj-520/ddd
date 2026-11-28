package org.example.test;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.infrastructure.redis.IRedisService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBitSet;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.TimeUnit;

/**
 * Redis 封装层验证测试
 *
 * <p>
 * 覆盖：KV 读写、过期、删除、SETNX 幂等、位图读写、下标计算稳定性、分布式锁。
 * </p>
 */
@Slf4j
@SpringBootTest
@DisplayName("Redis 封装层测试")
public class RedisServiceTest {

    private static final String KEY_PREFIX = "ddd:test:";
    private static final String KEY_KV = KEY_PREFIX + "kv";
    private static final String KEY_NX = KEY_PREFIX + "nx";
    private static final String KEY_BITMAP = KEY_PREFIX + "bitmap";
    private static final String KEY_LOCK = KEY_PREFIX + "lock";

    @Resource
    private IRedisService redisService;

    @AfterEach
    public void clean() {
        redisService.remove(KEY_KV);
        redisService.remove(KEY_NX);
        redisService.remove(KEY_BITMAP);
        redisService.remove(KEY_LOCK);
    }

    @Test
    @DisplayName("KV 读写与删除")
    public void test_kv() {
        redisService.setValue(KEY_KV, "hello");
        Assertions.assertEquals("hello", redisService.getValue(KEY_KV));
        Assertions.assertTrue(redisService.isExists(KEY_KV));

        redisService.remove(KEY_KV);
        Assertions.assertFalse(redisService.isExists(KEY_KV));
        Assertions.assertNull(redisService.getValue(KEY_KV));
    }

    @Test
    @DisplayName("KV 带过期时间写入")
    public void test_kv_with_expired() {
        redisService.setValue(KEY_KV, "with-ttl", 60000);
        Assertions.assertEquals("with-ttl", redisService.getValue(KEY_KV));
    }

    @Test
    @DisplayName("SETNX 幂等：第二次写入失败")
    public void test_set_nx() {
        Assertions.assertTrue(redisService.setNx(KEY_NX));
        Assertions.assertFalse(redisService.setNx(KEY_NX));
    }

    @Test
    @DisplayName("SETNX 带过期时间")
    public void test_set_nx_with_expired() {
        Assertions.assertTrue(redisService.setNx(KEY_NX, 60, TimeUnit.SECONDS));
        Assertions.assertFalse(redisService.setNx(KEY_NX, 60, TimeUnit.SECONDS));
    }

    @Test
    @DisplayName("位图：写入成员后读取命中，统计人数正确")
    public void test_bitmap() {
        RBitSet bitSet = redisService.getBitSet(KEY_BITMAP);
        Assertions.assertFalse(bitSet.isExists());

        int index1 = redisService.getIndexFromUserId("user001");
        int index2 = redisService.getIndexFromUserId("user002");
        int index3 = redisService.getIndexFromUserId("user003");

        bitSet.set(index1, true);
        bitSet.set(index2, true);

        Assertions.assertTrue(bitSet.get(index1));
        Assertions.assertTrue(bitSet.get(index2));
        Assertions.assertFalse(bitSet.get(index3));
        Assertions.assertEquals(2L, bitSet.cardinality()); // 对应 Redis BITCOUNT
    }

    @Test
    @DisplayName("位图：一步到位写法 setBit/getBit/bitCount/bitExists")
    public void test_bitmap_onestep() {
        Assertions.assertFalse(redisService.bitExists(KEY_BITMAP));

        int index1 = redisService.getIndexFromUserId("user001");
        int index2 = redisService.getIndexFromUserId("user002");

        redisService.setBit(KEY_BITMAP, index1, true);
        redisService.setBit(KEY_BITMAP, index2, true);

        Assertions.assertTrue(redisService.bitExists(KEY_BITMAP));
        Assertions.assertTrue(redisService.getBit(KEY_BITMAP, index1));
        Assertions.assertTrue(redisService.getBit(KEY_BITMAP, index2));
        Assertions.assertFalse(redisService.getBit(KEY_BITMAP, redisService.getIndexFromUserId("user003")));
        Assertions.assertEquals(2L, redisService.bitCount(KEY_BITMAP));
    }

    @Test
    @DisplayName("位图：批量 setBits 一次往返写入多个下标")
    public void test_bitmap_batch() {
        long[] indexes = new long[] {
                redisService.getIndexFromUserId("user001"),
                redisService.getIndexFromUserId("user002"),
                redisService.getIndexFromUserId("user003")
        };
        redisService.setBits(KEY_BITMAP, indexes);

        Assertions.assertEquals(3L, redisService.bitCount(KEY_BITMAP));
        for (long index : indexes) {
            Assertions.assertTrue(redisService.getBit(KEY_BITMAP, index));
        }
    }

    @Test
    @DisplayName("下标计算：同一 userId 稳定，不同 userId 不同")
    public void test_index_stable() {
        int first = redisService.getIndexFromUserId("user001");
        int second = redisService.getIndexFromUserId("user001");
        int other = redisService.getIndexFromUserId("user002");

        Assertions.assertEquals(first, second);
        Assertions.assertNotEquals(first, other);
        Assertions.assertTrue(first >= 0);
    }

    @Test
    @DisplayName("分布式锁：可加锁可释放")
    public void test_lock() {
        var lock = redisService.getLock(KEY_LOCK);
        Assertions.assertTrue(lock.isLocked() == false);

        lock.lock();
        try {
            Assertions.assertTrue(lock.isLocked());
        } finally {
            lock.unlock();
        }
        Assertions.assertFalse(lock.isLocked());
    }

}
