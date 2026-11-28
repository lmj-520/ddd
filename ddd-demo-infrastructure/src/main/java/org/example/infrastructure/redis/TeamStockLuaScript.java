package org.example.infrastructure.redis;

import java.util.List;

/**
 * 拼团团库存的 Lua 脚本
 * <p>
 * 目的：把「读上限 → 加计数 → 判满 → 必要时退号」压成一次网络往返。
 * 远程 Redis 的瓶颈在往返次数（本机实测 RTT p50 55ms / p99 1084ms），
 * 4 次往返合成 1 次后，单请求的 Redis 等待时间下降到原来的四分之一。
 * </p>
 * <p>
 * 脚本在 Redis 服务端原子执行，中途不会被其他请求插入，
 * 因此不再需要额外的分段锁 —— 计数与判满本身就是一个原子动作。
 * </p>
 * <p>
 * 数值参数必须以 {@code Integer} 形式传入：Redisson 会用 JsonJacksonCodec 编码 ARGV，
 * {@code Long} 会被编码成 {@code ["java.lang.Long",3]} 导致 {@code tonumber} 取不到值。
 * </p>
 */
public final class TeamStockLuaScript {

    /**
     * 开团初始化：写入占用计数（初值 1）与人数上限，两个 key 同时带上 TTL
     * <p>
     * KEYS[1]=占用计数 key，KEYS[2]=人数上限 key
     * ARGV[1]=计数初值，ARGV[2]=TTL 秒，ARGV[3]=人数上限
     * </p>
     */
    public static final String INIT = "redis.call('SET', KEYS[1], ARGV[1], 'EX', tonumber(ARGV[2]))\n"
            + "redis.call('SET', KEYS[2], ARGV[3], 'EX', tonumber(ARGV[2]))\n"
            + "return {1}";

    /**
     * 老团参团预筛：读上限 → 加计数 → 判满（超限则当场退号）
     * <p>
     * KEYS[1]=占用计数 key，KEYS[2]=人数上限 key
     * 返回值：1=占位成功，0=团已满，2=降级（上限或计数读不到）
     * </p>
     */
    public static final String OCCUPY = "local raw = redis.call('GET', KEYS[2])\n"
            + "if not raw then return {2} end\n"
            + "local cleaned = string.gsub(raw, '\"', '')\n"
            + "local limit = tonumber(cleaned)\n"
            + "if not limit then return {2} end\n"
            + "if redis.call('EXISTS', KEYS[1]) == 0 then return {2} end\n"
            + "local count = redis.call('INCR', KEYS[1])\n"
            + "if count > limit then\n"
            + "  redis.call('DECR', KEYS[1])\n"
            + "  return {0}\n"
            + "end\n"
            + "return {1}";

    /**
     * 退号：计数 -1（计数器不存在或已为 0 时不动）
     * <p>
     * KEYS[1]=占用计数 key
     * </p>
     */
    public static final String RELEASE = "if redis.call('EXISTS', KEYS[1]) == 0 then return {0} end\n"
            + "local count = tonumber(redis.call('GET', KEYS[1]))\n"
            + "if not count or count <= 0 then return {0} end\n"
            + "return {redis.call('DECR', KEYS[1])}";

    /** 脚本返回码：占位成功 */
    public static final int CODE_OCCUPIED = 1;

    /** 脚本返回码：团已满 */
    public static final int CODE_FULL = 0;

    /** 脚本返回码：降级（读不到上限或计数，交给数据库裁决） */
    public static final int CODE_DEGRADED = 2;

    private TeamStockLuaScript() {
    }

    /**
     * 取脚本返回码
     *
     * @param result      脚本返回值（MULTI 模式为 List）
     * @param defaultCode 取不到时的兜底返回码
     * @return 返回码
     */
    public static int resultCode(Object result, int defaultCode) {
        if (result instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Number number) {
                return number.intValue();
            }
        }
        if (result instanceof Number number) {
            return number.intValue();
        }
        return defaultCode;
    }

}
