package org.example.config;

import com.alibaba.csp.sentinel.annotation.aspectj.SentinelResourceAspect;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Sentinel 切面注册
 *
 * <p>
 * 【关键】{@code @SentinelResource} 的拦截逻辑写在 {@link SentinelResourceAspect} 这个 AspectJ 切面里，
 * 而切面必须是一个 Spring Bean，Spring 的 AOP 代理器才会把切面织入目标对象。
 * </p>
 *
 * <p>
 * 如果不注册这个 Bean：<b>不报错、不限流、不熔断</b>——注解形同虚设，
 * 这是 Sentinel 接入最常见的坑（规则明明加载成功，方法却完全没被保护）。
 * </p>
 *
 * <p>
 * Spring Boot 的 AopAutoConfiguration 会自动开启 @EnableAspectJAutoProxy(proxyTargetClass=true)，
 * 前提是 classpath 上有 aspectjweaver（由 sentinel-annotation-aspectj 传递进来）。
 * </p>
 */
@Configuration
public class SentinelAspectConfig {

    /**
     * Sentinel 资源注解切面
     */
    @Bean
    public SentinelResourceAspect sentinelResourceAspect() {
        return new SentinelResourceAspect();
    }

}
