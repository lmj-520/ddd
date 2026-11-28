package org.example.mcp.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * MCP 请求的可观测过滤器
 * <p>
 * 作用：
 * <ol>
 *   <li>把 MCP 会话 ID（{@code Mcp-Session-Id}）写进 MDC，
 *       这样一次多轮 AI 对话里的所有工具调用都能用同一个 sessionId 串起来检索；</li>
 *   <li>记录每个 MCP 请求的方法、URI、耗时与响应状态，
 *       排查「AI 调工具慢 / 调工具报错」时不用去翻 ELK 猜。</li>
 * </ol>
 * </p>
 * <p>
 * traceId 由 app 模块的 {@code TraceIdFilter} 统一写入，本类不重复处理。
 * MCP 工具方法在请求线程同步执行（Streamable HTTP 的 handlePost 内部用 Mono.block()），
 * 所以 MDC 在工具方法里同样可见，链路不会断。
 * </p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class McpTraceFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(McpTraceFilter.class);

    private static final String SESSION_ID_HEADER = "Mcp-Session-Id";

    private static final String MDC_SESSION_ID = "mcp-session-id";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 只作用于 MCP 端点，避免所有业务请求都打一条 MCP 日志
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith("/mcp");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String sessionId = request.getHeader(SESSION_ID_HEADER);
        if (sessionId != null && !sessionId.isBlank()) {
            MDC.put(MDC_SESSION_ID, sessionId);
        }
        long start = System.currentTimeMillis();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long cost = System.currentTimeMillis() - start;
            log.info("MCP request done, method={}, uri={}, status={}, cost={}ms, sessionId={}",
                    request.getMethod(), request.getRequestURI(), response.getStatus(), cost,
                    sessionId == null ? "-" : sessionId);
            MDC.remove(MDC_SESSION_ID);
        }
    }

}
