package org.example.infrastructure.redis;

import org.redisson.api.RBitSet;
import org.redisson.api.RLock;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Redis 服务
 *
 * <p>
 * 这里只做 Redis 命令的薄封装，不含任何业务语义。
 * 业务侧（仓储、领域服务）按需注入使用。
 * </p>
 */
public interface IRedisService {

    /**
     * 设置指定 key 的值
     *
     * @param key   键
     * @param value 值
     */
    <T> void setValue(String key, T value);

    /**
     * 设置指定 key 的值，并设置过期时间
     *
     * @param key     键
     * @param value   值
     * @param expired 过期时间（毫秒）
     */
    <T> void setValue(String key, T value, long expired);

    /**
     * 获取指定 key 的值
     *
     * @param key 键
     * @return 值
     */
    <T> T getValue(String key);

    /**
     * 移除指定 key
     *
     * @param key 键
     */
    void remove(String key);

    /**
     * 判断指定 key 是否存在
     *
     * @param key 键
     * @return true/false
     */
    boolean isExists(String key);

    /**
     * 获取位图（Bitmap）
     *
     * <p>
     * 位图用于存储海量集合：每个成员占 1 bit，下标由 {@link #getIndexFromUserId(String)} 计算得出。
     * </p>
     *
     * <p>
     * 注意：这里返回的只是"绑定 key 的命令对象"，调用本方法不会产生网络请求，
     * 真正的读写发生在后续的 set/get 调用里。业务侧请优先用
     * {@link #setBit(String, long, boolean)} / {@link #getBit(String, long)}
     * 等一步到位的写法。
     * </p>
     *
     * @param key 键
     * @return 位图
     */
    <T> RBitSet getBitSet(String key);

    /**
     * 设置位图的某一位（对应 Redis SETBIT）
     *
     * @param key   键
     * @param index 位下标
     * @param value true=置 1，false=置 0
     */
    void setBit(String key, long index, boolean value);

    /**
     * 批量把多个位置 1（对应 Redis BITFIELD，一次网络往返搞定全部下标）
     *
     * <p>
     * 跑批写入人群时用它替代循环调用 setBit，避免 N 个用户 N 次往返。
     * </p>
     *
     * @param key     键
     * @param indexes 位下标数组
     */
    void setBits(String key, long[] indexes);

    /**
     * 读取位图的某一位（对应 Redis GETBIT）
     *
     * @param key   键
     * @param index 位下标
     * @return true=该位为 1
     */
    boolean getBit(String key, long index);

    /**
     * 统计位图中 1 的个数（对应 Redis BITCOUNT）
     *
     * @param key 键
     */
    long bitCount(String key);

    /**
     * 判断位图是否存在
     *
     * @param key 键
     */
    boolean bitExists(String key);

    /**
     * 分布式锁（可重入）
     *
     * @param key 键
     * @return Lock
     */
    RLock getLock(String key);

    /**
     * 写入 key（仅当 key 不存在时成功），常用于接口防重复提交
     *
     * @param key 键
     * @return true=写入成功（首次），false=key 已存在
     */
    Boolean setNx(String key);

    /**
     * 写入 key（仅当 key 不存在时成功），并设置过期时间
     *
     * @param key      键
     * @param expired  过期时间
     * @param timeUnit 时间单位
     * @return true=写入成功（首次），false=key 已存在
     */
    Boolean setNx(String key, long expired, TimeUnit timeUnit);

    /**
     * 执行 Lua 脚本（服务端原子执行）
     *
     * <p>
     * 多个 Redis 命令打包成一次网络往返：脚本在服务端原子执行完毕后，
     * 无论执行多少条命令，客户端只承受一次 RTT。
     * </p>
     * <p>
     * 关键约束：脚本内访问的所有 key 必须落在同一个 slot，
     * 否则集群模式下会报 CROSSSLOT 错误。
     * </p>
     *
     * @param script Lua 脚本源码
     * @param keys   参与脚本的 key 列表
     * @return 脚本返回值
     */
    Object eval(String script, List<Object> keys, Object... args);

    /**
     * 计算 userId 在位图中的下标
     *
     * <p>
     * MD5 → BigInteger → 对 Integer.MAX_VALUE 取模，保证：
     * </p>
     * <ul>
     * <li>稳定：同一 userId 任何时候、任何系统算出的下标一致（多系统可共用同一份位图）</li>
     * <li>均匀：打散连号 ID，避免位图前段过度集中</li>
     * </ul>
     *
     * @param userId 用户ID
     * @return 位下标
     */
    default int getIndexFromUserId(String userId) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hashBytes = md.digest(userId.getBytes(StandardCharsets.UTF_8));
            // 转成正整数，避免高位符号位造成负数
            BigInteger bigInt = new BigInteger(1, hashBytes);
            // 取模确保索引落在 int 范围内
            return bigInt.mod(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("MD5 algorithm not found", e);
        }
    }

}
