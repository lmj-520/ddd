package org.example.mcp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * MCP 端点的 WebMvc 装配
 * <p>
 * 为什么走 {@link WebMvcConfigurer#addInterceptors} 而不是 {@code @RequestMapping} 控制器：
 * MCP 端点由 Spring AI 的 {@code RouterFunctionMapping} 提供（它继承自
 * {@code AbstractHandlerMapping}，order = -1，优先级高于 RequestMappingHandlerMapping），
 * 并不是一个普通 Controller。Spring 的 {@code WebMvcConfigurationSupport} 在构造
 * {@code routerFunctionMapping} 时同样调用了 {@code setInterceptors(getInterceptors(...))}，
 * 所以注册在 {@code WebMvcConfigurer} 上的拦截器对 MCP 端点是生效的。
 * </p>
 */
@Configuration
public class McpWebMvcConfig implements WebMvcConfigurer {

    /** SSE 传输的建连端点（默认 /sse），仅作兜底拦截 */
    private static final String SSE_ENDPOINT = "/sse";

    /** SSE 传输的消息端点（默认 /mcp/message），仅作兜底拦截 */
    private static final String SSE_MESSAGE_ENDPOINT = "/mcp/message";

    private final McpAuthInterceptor mcpAuthInterceptor;

    /** MCP 端点路径，与 spring.ai.mcp.server.streamable-http.mcp-endpoint 保持一致 */
    @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}")
    private String mcpEndpoint;

    public McpWebMvcConfig(McpAuthInterceptor mcpAuthInterceptor) {
        this.mcpAuthInterceptor = mcpAuthInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 只拦 MCP 端点，绝不能用 /**，否则会误伤所有业务接口
        registry.addInterceptor(mcpAuthInterceptor).addPathPatterns(mcpEndpoint);

        // 兜底：把 SSE 传输的两个端点也纳入鉴权。
        // MCP 端点的路径由 spring.ai.mcp.server.protocol 决定：
        //   - STREAMABLE -> /mcp（单端点）
        //   - SSE        -> /sse（建连）+ /mcp/message（发消息）
        // 当前配置固定为 STREAMABLE，这两个路径不会存在；但若有人把 protocol 改回 SSE，
        // 拦截器仍能覆盖住，不会出现「换了协议就绕过鉴权」的口子。
        registry.addInterceptor(mcpAuthInterceptor).addPathPatterns(SSE_ENDPOINT, SSE_MESSAGE_ENDPOINT);
    }

}
