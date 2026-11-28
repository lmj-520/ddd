package org.example.mcp.config;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * MCP 端点鉴权拦截器单元测试
 * <p>
 * 覆盖：fail-closed（token 未配置直接拒绝）、两种传参方式、错误 token 拒绝。
 * </p>
 */
@DisplayName("MCP 端点鉴权测试")
public class McpAuthInterceptorTest {

    private static final String TOKEN = "test-mcp-token";

    private McpAuthInterceptor interceptor;

    @BeforeEach
    public void setUp() {
        interceptor = new McpAuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "mcpToken", TOKEN);
    }

    @Test
    @DisplayName("token 未配置时 fail-closed：直接 401，不放行")
    public void test_fail_closed_when_token_not_configured() throws Exception {
        ReflectionTestUtils.setField(interceptor, "mcpToken", "  ");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean pass = interceptor.preHandle(request, response, new Object());

        Assertions.assertFalse(pass, "未配置 token 时不应放行");
        Assertions.assertEquals(401, response.getStatus(), "应返回 401");
    }

    @Test
    @DisplayName("Authorization: Bearer <token> 校验通过")
    public void test_bearer_token_pass() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer " + TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean pass = interceptor.preHandle(request, response, new Object());

        Assertions.assertTrue(pass, "Bearer token 正确时应放行");
        Assertions.assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("X-Mcp-Token 头校验通过（兼容不便设置 Authorization 的客户端）")
    public void test_custom_header_token_pass() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("X-Mcp-Token", TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean pass = interceptor.preHandle(request, response, new Object());

        Assertions.assertTrue(pass, "X-Mcp-Token 正确时应放行");
    }

    @Test
    @DisplayName("错误 token / 无 token 一律 401")
    public void test_wrong_or_missing_token_rejected() throws Exception {
        MockHttpServletRequest wrong = new MockHttpServletRequest("POST", "/mcp");
        wrong.addHeader("Authorization", "Bearer wrong-token");
        MockHttpServletResponse wrongResponse = new MockHttpServletResponse();
        Assertions.assertFalse(interceptor.preHandle(wrong, wrongResponse, new Object()));
        Assertions.assertEquals(401, wrongResponse.getStatus());

        MockHttpServletRequest missing = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse missingResponse = new MockHttpServletResponse();
        Assertions.assertFalse(interceptor.preHandle(missing, missingResponse, new Object()));
        Assertions.assertEquals(401, missingResponse.getStatus());
    }

}
