package org.example.config;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Sentinel 规则注册
 *
 * <p>
 * 流程：yml 配置 → SentinelRuleProperties（Step 2 绑定） → 这里转换成 Sentinel 规则对象
 * → 注册进 Sentinel 引擎 → @SentinelResource 标注的方法开始受保护。
 * </p>
 * <p>
 * 没有这一步，@SentinelResource 不会报错，但也不会限流（静默失效）。
 * </p>
 */
@Slf4j
@Component
public class SentinelRuleConfig {

    @Resource
    private SentinelRuleProperties properties;

    /**
     * 启动时把配置注册进 Sentinel 引擎
     */
    @PostConstruct
    public void loadRules() {

        List<FlowRule> flowRules = new ArrayList<>();
        for (SentinelRuleProperties.Flow f : properties.getFlow()) {
            FlowRule rule = new FlowRule(f.getResource())
                    .setGrade(null == f.getGrade() ? RuleConstant.FLOW_GRADE_QPS : f.getGrade())
                    .setCount(f.getCount())
                    .setStrategy(null == f.getStrategy() ? RuleConstant.STRATEGY_DIRECT : f.getStrategy())
                    .setControlBehavior(null == f.getControlBehavior()
                            ? RuleConstant.CONTROL_BEHAVIOR_DEFAULT : f.getControlBehavior());
            flowRules.add(rule);
        }
        FlowRuleManager.loadRules(flowRules);

        List<DegradeRule> degradeRules = new ArrayList<>();
        for (SentinelRuleProperties.Degrade d : properties.getDegrade()) {
            DegradeRule rule = new DegradeRule(d.getResource())
                    .setGrade(null == d.getGrade() ? RuleConstant.DEGRADE_GRADE_RT : d.getGrade())
                    .setCount(d.getCount())
                    .setSlowRatioThreshold(null == d.getSlowRatioThreshold() ? 0.5d : d.getSlowRatioThreshold())
                    .setTimeWindow(null == d.getTimeWindow() ? 10 : d.getTimeWindow())
                    .setMinRequestAmount(null == d.getMinRequestAmount() ? 20 : d.getMinRequestAmount())
                    .setStatIntervalMs(null == d.getStatIntervalMs() ? 10000 : d.getStatIntervalMs());
            degradeRules.add(rule);
        }
        DegradeRuleManager.loadRules(degradeRules);

        log.info("Sentinel 规则加载完成：限流 {} 条，熔断 {} 条",
                flowRules.size(), degradeRules.size());
    }
}