package org.example.config;

import lombok.extern.slf4j.Slf4j;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.codec.JsonJacksonCodec;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Redis 客户端配置，使用 Redisson
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(RedisClientConfigProperties.class)
public class RedisClientConfig {

    /**
     * 连接池预热并发数：与连接池容量一致，一次把池建满。
     * 少建几条的话，高并发首波仍要现场建连，那部分延迟就落到了第一个用户请求上。
     */
    private static final int WARMUP_CONCURRENCY = 64;

    /**
     * 连接池预热超时（秒）：不能拖慢启动
     */
    private static final int WARMUP_TIMEOUT_SECONDS = 15;

    @Bean("redissonClient")
    @Primary
    @ConditionalOnMissingBean(RedissonClient.class)
    public RedissonClient redissonClient(ConfigurableApplicationContext applicationContext,
            RedisClientConfigProperties properties) {
        Config config = new Config();
        // 延迟初始化：不启动时立刻连 Redis，第一次用的时候才建连接
        config.setLazyInitialization(true);
        // 设定编解码器，value 直接以 JSON 存读
        config.setCodec(JsonJacksonCodec.INSTANCE);

        SingleServerConfig server = config.useSingleServer()
                .setAddress("redis://" + properties.getHost() + ":" + properties.getPort())
                .setConnectionPoolSize(properties.getPoolSize())
                .setConnectionMinimumIdleSize(properties.getMinIdleSize())
                .setIdleConnectionTimeout(properties.getIdleTimeout())
                .setConnectTimeout(properties.getConnectTimeout())
                .setRetryAttempts(properties.getRetryAttempts())
                .setRetryDelay(attempt -> Duration.ofMillis(properties.getRetryInterval()))
                .setPingConnectionInterval(properties.getPingInterval())
                .setKeepAlive(properties.isKeepAlive());

        // 服务端未设置密码时不能下发 AUTH，否则会报
        // ERR AUTH <password> called without any password configured for the default
        // user
        if (StringUtils.hasText(properties.getPassword())) {
            server.setPassword(properties.getPassword());
        }

        RedissonClient client = Redisson.create(config);
        // 在这里预热连接池，而不是等到第一个业务请求。
        // 远程 Redis 的建连并不快（实测经 NAT 转发单次约 80ms），
        // 连接池一次性建满时若让首个请求去承担这个代价，
        // 它会把首波请求拖到数秒（实测超过 9 秒），并连带误触发慢调用熔断。
        warmUpConnections(client);
        return client;
    }

    /**
     * 预热 Redis 连接池
     *
     * <p>预热失败不阻断启动：Redis 暂时不可用时应用仍应能起来，
     * 等它恢复后连接池会按需重建。</p>
     */
    private void warmUpConnections(RedissonClient client) {
        long start = System.currentTimeMillis();
        // 第一条连接必须串行建立：Redisson 懒初始化时，多个线程并发触发首条连接会
        // 在 lazyConnect 的锁上排队，串行先建好一条，后续并发才能各自建连。
        try {
            client.getBucket("warmup:seed").isExists();
        } catch (Throwable t) {
            log.warn("Redis连接池预热失败(Redis不可用)，继续启动 cause:{}", t.getMessage());
            return;
        }
        ExecutorService executor = Executors.newFixedThreadPool(WARMUP_CONCURRENCY);
        CountDownLatch latch = new CountDownLatch(WARMUP_CONCURRENCY);
        List<Throwable> errors = new ArrayList<>();
        try {
            for (int i = 0; i < WARMUP_CONCURRENCY; i++) {
                executor.execute(() -> {
                    try {
                        // 带读操作的命令，确保连接真正建立并完成 AUTH
                        client.getBucket("warmup:" + System.nanoTime()).isExists();
                    } catch (Throwable t) {
                        synchronized (errors) {
                            errors.add(t);
                        }
                    } finally {
                        latch.countDown();
                    }
                });
            }
            if (!latch.await(WARMUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("Redis连接池预热超时({}s)，继续启动", WARMUP_TIMEOUT_SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            executor.shutdownNow();
        }
        log.info("Redis连接池预热完成，耗时{}ms，失败{}次",
                System.currentTimeMillis() - start, errors.size());
    }

}
