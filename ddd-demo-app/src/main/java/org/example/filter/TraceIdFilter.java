package org.example.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 全局 traceId 过滤器
 * <p>
 * 解决的问题：ELK 里检索链路时，没有 traceId 就只能靠时间窗 + 关键字猜，
 * 一次请求打到了 MQ 消费者、定时任务、线程池子线程后更是彻底断链。
 * </p>
 * <p>
 * 做法：
 * <ol>
 *   <li>优先复用上游透传的 {@code X-Trace-Id}，没有则生成一个 32 位无横线 UUID；</li>
 *   <li>写入 MDC（key 分别为 {@code trace-id}、{@code ServiceId}），让 logback pattern 能取到；</li>
 *   <li>回写响应头 {@code X-Trace-Id}，便于前端/调用方在报错时把 traceId 甩给我们定位；</li>
 *   <li>finally 清理 MDC —— 线程池会复用线程，不清理会串号（这是最常见的踩坑点）。</li>
 * </ol>
 * </p>
 * <p>
 * 放在 app 模块而不是 trigger：MCP 端点虽然不是 @RestController，
 * 但它同样是 Servlet 请求（由 RouterFunctionMapping 分发），
 * 放在这里能一次覆盖 HTTP 与 MCP 两个入口。
 * </p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TraceIdFilter extends OncePerRequestFilter {

    /** traceId 请求/响应头 */
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    /** MDC key：链路 ID */
    public static final String MDC_TRACE_ID = "trace-id";

    /** MDC key：服务标识 */
    public static final String MDC_SERVICE_ID = "ServiceId";

    /** 服务标识，写入 MDC 便于多服务部署时区分日志来源 */
    @Value("${spring.application.name:ddd-demo-app}")
    private String serviceId;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = resolveTraceId(request);
        MDC.put(MDC_TRACE_ID, traceId);
        MDC.put(MDC_SERVICE_ID, serviceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 必须在 finally 里清理：Tomcat 线程池会复用线程，残留的 traceId 会污染下一个请求的日志
            MDC.remove(MDC_TRACE_ID);
            MDC.remove(MDC_SERVICE_ID);
        }
    }

    /**
     * 取上游透传的 traceId，没有则生成新的
     */
    private String resolveTraceId(HttpServletRequest request) {
        String headerTraceId = request.getHeader(TRACE_ID_HEADER);
        if (headerTraceId != null && !headerTraceId.isBlank() && headerTraceId.length() <= 64) {
            return headerTraceId.trim();
        }
        return UUID.randomUUID().toString().replace("-", "");
    }

}
