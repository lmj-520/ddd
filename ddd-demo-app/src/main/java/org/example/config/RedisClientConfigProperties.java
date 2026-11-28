package org.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Redis 连接配置
 * 对应 yml 中的 redis.sdk.config 节点
 */
@Data
@ConfigurationProperties(prefix = "redis.sdk.config", ignoreInvalidFields = true)
public class RedisClientConfigProperties {

    /** 主机地址 */
    private String host;
    /** 端口 */
    private int port;
    /** 密码 */
    private String password;
    /** 连接池大小，默认 64 */
    private int poolSize = 64;
    /** 最小空闲连接数，默认 10 */
    private int minIdleSize = 10;
    /** 空闲连接最大存活时间（毫秒），默认 10000 */
    private int idleTimeout = 10000;
    /** 连接超时时间（毫秒），默认 10000 */
    private int connectTimeout = 10000;
    /** 连接重试次数，默认 3 */
    private int retryAttempts = 3;
    /** 连接重试间隔（毫秒），默认 1000 */
    private int retryInterval = 1000;
    /** 定期检查连接的时间间隔（毫秒），0 表示不检查 */
    private int pingInterval = 0;
    /** 是否保持长连接，默认 true */
    private boolean keepAlive = true;

}
