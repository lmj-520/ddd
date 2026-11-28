package org.example.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Sentinel 规则配置（绑定 application.yml 的 sentinel.rules）
 *
 * <p>
 * 这只是普通的配置载体，和 Sentinel 无关；
 * Sentinel 本身不认识 yml，是 Step 3 把它转成 Sentinel 规则对象再注册进引擎。
 * </p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "sentinel.rules")
public class SentinelRuleProperties {

    /** 限流规则列表 */
    private List<Flow> flow = new ArrayList<>();

    /** 熔断规则列表 */
    private List<Degrade> degrade = new ArrayList<>();

    /**
     * 限流规则
     */
    @Data
    public static class Flow {
        /** 资源名，与 @SentinelResource 的 value 一致 */
        private String resource;
        /** 限流维度：1=QPS，0=并发线程数 */
        private Integer grade;
        /** 阈值 */
        private Integer count;
        /** 限流策略：0=直接，1=关联，2=链路 */
        private Integer strategy;
        /** 流控行为：0=拒绝，1=预热，2=匀速排队 */
        private Integer controlBehavior;
    }

    /**
     * 熔断规则
     */
    @Data
    public static class Degrade {
        /** 资源名 */
        private String resource;
        /** 熔断策略：0=慢调用比例，1=异常比例，2=异常数 */
        private Integer grade;
        /** 熔断阈值：grade=0 时是慢调用 RT(毫秒)，grade=2 时是异常数 */
        private Integer count;
        /** 慢调用比例阈值 */
        private Double slowRatioThreshold;
        /** 熔断持续时长（秒） */
        private Integer timeWindow;
        /** 最小请求数，低于此值不判定 */
        private Integer minRequestAmount;
        /** 统计窗口（毫秒） */
        private Integer statIntervalMs;
    }
}