package org.example.test;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.mcp.tool.ActivityConfigTools;
import org.example.mcp.tool.MarketQueryTools;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Map;

/**
 * MCP 工具层测试
 * <p>
 * 验证三个只读工具能落到真实业务数据、返回结构化结果，且写操作没有被暴露。
 * 工具方法与 HTTP 侧共用同一条 domain 链路，所以这里断言的字段与
 * {@link TrialTreeTest} 一致，回归时两边能互相印证。
 * </p>
 */
@Slf4j
@SpringBootTest
@DisplayName("MCP 工具测试")
public class McpToolsTest {

    private static final Long ACTIVITY_ID = 100123L;
    private static final String GOODS_ID = "9890001";
    private static final String USER_ID = "user001";

    @Resource
    private MarketQueryTools marketQueryTools;

    @Resource
    private ActivityConfigTools activityConfigTools;

    @Test
    @DisplayName("试算工具：返回真实优惠价格，source/channel 走配置默认值")
    public void test_query_group_buy_market_config() {
        // 故意不传 source/channel，验证工具层用配置默认值（s01 / c01）兜底
        Map<String, Object> result = marketQueryTools.queryGroupBuyMarketConfig(GOODS_ID, USER_ID, null, null);

        Assertions.assertNotNull(result);
        Assertions.assertEquals(Boolean.TRUE, result.get("success"), "试算应成功");
        Assertions.assertEquals(GOODS_ID, result.get("goodsId"));
        Assertions.assertEquals(ACTIVITY_ID, result.get("activityId"));
        Assertions.assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) result.get("originalPrice")));
        Assertions.assertEquals(0, new BigDecimal("10.00").compareTo((BigDecimal) result.get("deductionPrice")));
        Assertions.assertEquals(0, new BigDecimal("90.00").compareTo((BigDecimal) result.get("payPrice")));
        Assertions.assertEquals(3, result.get("targetCount"));
        Assertions.assertEquals("s01", result.get("source"), "source 应取配置默认值");
        Assertions.assertEquals("c01", result.get("channel"), "channel 应取配置默认值");
        // 日期统一格式化成字符串，便于模型理解
        Assertions.assertTrue(String.valueOf(result.get("startTime")).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
    }

    @Test
    @DisplayName("试算工具：商品无营销配置时返回结构化失败，而不是抛异常")
    public void test_query_group_buy_market_config_not_exist() {
        Map<String, Object> result = marketQueryTools.queryGroupBuyMarketConfig("not_exist_goods", USER_ID, null, null);

        Assertions.assertNotNull(result);
        Assertions.assertEquals(Boolean.FALSE, result.get("success"), "不存在的商品应失败");
        Assertions.assertNotNull(result.get("code"), "失败应带错误码");
        Assertions.assertNotNull(result.get("info"), "失败应带错误原因");
    }

    @Test
    @DisplayName("查团工具：返回小组列表结构，无小组时为空列表而非 null")
    public void test_query_group_buy_progress() {
        Map<String, Object> result = activityConfigTools.queryGroupBuyProgress(ACTIVITY_ID);

        Assertions.assertNotNull(result);
        Assertions.assertEquals(Boolean.TRUE, result.get("success"));
        Assertions.assertEquals(ACTIVITY_ID, result.get("activityId"));
        Assertions.assertNotNull(result.get("teams"), "teams 不应为 null");
        Assertions.assertInstanceOf(java.util.List.class, result.get("teams"));
    }

    @Test
    @DisplayName("查活动配置工具：直读数据库真值")
    public void test_query_activity_config() {
        Map<String, Object> result = activityConfigTools.queryActivityConfig(ACTIVITY_ID);

        Assertions.assertNotNull(result);
        Assertions.assertEquals(Boolean.TRUE, result.get("success"));
        Assertions.assertEquals(ACTIVITY_ID, result.get("activityId"));
        Assertions.assertEquals("ZJ00123", result.get("discountId"));
        Assertions.assertEquals(3, result.get("target"));
        Assertions.assertEquals(1, result.get("status"));
        Assertions.assertNotNull(result.get("updateTime"));
    }

    @Test
    @DisplayName("写操作未被暴露为工具：只有 3 个只读工具")
    public void test_only_readonly_tools_registered() {
        // 工具方法必须带 @McpTool 注解，参数里不出现写操作的语义
        Assertions.assertTrue(MarketQueryTools.class.getDeclaredMethods().length > 0);
        long toolCount = java.util.Arrays.stream(MarketQueryTools.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(org.springaicommunity.mcp.annotation.McpTool.class))
                .count()
                + java.util.Arrays.stream(ActivityConfigTools.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(org.springaicommunity.mcp.annotation.McpTool.class))
                .count();
        Assertions.assertEquals(3, toolCount, "应只有 3 个只读工具被注册");
    }

}
