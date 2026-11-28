package org.example.mcp.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * MCP 端点鉴权拦截器
 * <p>
 * 背景：Spring AI MCP Server 默认「裸奔」——任何能访问到端口的客户端都可以
 * {@code tools/list} 枚举全部工具并直接调用，等于绕过了 HTTP 层的所有鉴权。
 * 本项目 HTTP 侧已有 admin 拦截器（只管 {@code /admin/**}），MCP 端点不在其范围内，
 * 所以这里单独注册一个拦截器，只拦 {@code /mcp}。
 * </p>
 * <p>
 * 认证方式：{@code Authorization: Bearer <token>} 或 {@code X-Mcp-Token: <token>}。
 * 失败一律 401（fail-closed），且用固定时间比较防时序侧信道。
 * </p>
 */
@Component
public class McpAuthInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(McpAuthInterceptor.class);

    /** 自定义头，兼容不方便设置 Authorization 的客户端 */
    private static final String HEADER_MCP_TOKEN = "X-Mcp-Token";

    private static final String BEARER_PREFIX = "Bearer ";

    /** MCP 专用 token，与 admin token 相互独立、可单独轮换 */
    @Value("${mcp.auth.token:}")
    private String mcpToken;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        // 未配置 token = 不允许任何客户端接入（fail-closed）
        if (mcpToken == null || mcpToken.isBlank()) {
            log.error("MCP token 未配置，拒绝访问 /mcp");
            writeUnauthorized(response, "mcp token not configured");
            return false;
        }

        String presented = resolveToken(request);
        if (presented == null || !fixedTimeEquals(mcpToken, presented)) {
            log.warn("MCP 鉴权失败, uri={}, remote={}", request.getRequestURI(), request.getRemoteAddr());
            writeUnauthorized(response, "unauthorized");
            return false;
        }
        return true;
    }

    private String resolveToken(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(BEARER_PREFIX)) {
            return authorization.substring(BEARER_PREFIX.length()).trim();
        }
        String custom = request.getHeader(HEADER_MCP_TOKEN);
        return (custom == null || custom.isBlank()) ? null : custom.trim();
    }

    /**
     * 固定时间比较，避免通过响应耗时逐字节猜 token
     */
    private boolean fixedTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws Exception {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
        response.getWriter().flush();
    }

}
