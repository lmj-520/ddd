package org.example.infrastructure.redis;

import jakarta.annotation.Resource;
import org.redisson.api.RBitSet;
import org.redisson.api.RLock;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Redis 服务 - Redisson 实现
 *
 * <p>Redisson 是 Redis 的 Java 客户端封装，相比原生 RedisTemplate 少写大量样板代码，
 * 并额外提供分布式锁、队列、布隆过滤器等高级数据结构。</p>
 */
@Service("redissonService")
public class RedissonService implements IRedisService {

    @Resource
    private RedissonClient redissonClient;

    @Override
    public <T> void setValue(String key, T value) {
        redissonClient.<T>getBucket(key).set(value);
    }

    @Override
    public <T> void setValue(String key, T value, long expired) {
        redissonClient.<T>getBucket(key).set(value, Duration.ofMillis(expired));
    }

    @Override
    public <T> T getValue(String key) {
        return redissonClient.<T>getBucket(key).get();
    }

    @Override
    public void remove(String key) {
        redissonClient.getBucket(key).delete();
    }

    @Override
    public boolean isExists(String key) {
        return redissonClient.getBucket(key).isExists();
    }

    @Override
    public <T> RBitSet getBitSet(String key) {
        return redissonClient.getBitSet(key);
    }

    @Override
    public void setBit(String key, long index, boolean value) {
        redissonClient.getBitSet(key).set(index, value);
    }

    @Override
    public void setBits(String key, long[] indexes) {
        if (null == indexes || indexes.length == 0) {
            return;
        }
        // BITFIELD：一次往返写入全部下标
        redissonClient.getBitSet(key).set(indexes, true);
    }

    @Override
    public boolean getBit(String key, long index) {
        return redissonClient.getBitSet(key).get(index);
    }

    @Override
    public long bitCount(String key) {
        return redissonClient.getBitSet(key).cardinality();
    }

    @Override
    public boolean bitExists(String key) {
        return redissonClient.getBitSet(key).isExists();
    }

    @Override
    public RLock getLock(String key) {
        return redissonClient.getLock(key);
    }

    @Override
    public Boolean setNx(String key) {
        return redissonClient.getBucket(key).trySet("lock");
    }

    @Override
    public Boolean setNx(String key, long expired, TimeUnit timeUnit) {
        return redissonClient.getBucket(key).trySet("lock", expired, timeUnit);
    }

    @Override
    public Object eval(String script, List<Object> keys, Object... args) {
        // MULTI：脚本返回一个数组时按列表返回
        return redissonClient.getScript().eval(RScript.Mode.READ_WRITE,
                script, RScript.ReturnType.MULTI, keys, args);
    }

}
