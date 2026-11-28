package org.example.trigger.http.admin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 管理接口鉴权拦截器
 * <p>
 * 只对 /admin/** 生效：管理接口能改活动价格、成团人数、有效期，
 * 没有鉴权等于把线上配置裸露给任何人。
 * </p>
 * <p>
 * 这里是固定 Token 的最简实现，适合学习项目与内部工具；
 * 生产环境应升级为 JWT / OAuth2 + 网关统一鉴权。
 * </p>
 * <p>
 * 采用「失败即拒绝」（fail-closed）：未配置 Token 时同样拒绝，
 * 避免配置漏发导致管理接口裸奔。
 * </p>
 */
@Slf4j
@Component
public class AdminAuthInterceptor implements HandlerInterceptor {

    /** 管理端 token 请求头 */
    public static final String TOKEN_HEADER = "X-Admin-Token";

    @Value("${admin.api.token}")
    private String adminToken;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String requestToken = request.getHeader(TOKEN_HEADER);
        if (null == adminToken || adminToken.isEmpty()) {
            log.error("管理接口未配置 token(admin.api.token)，拒绝访问 uri:{}", request.getRequestURI());
            throw new AppException(ResponseCode.E0113);
        }
        if (null == requestToken || !equalsConstantTime(adminToken, requestToken)) {
            log.warn("管理接口鉴权失败 uri:{} remote:{}", request.getRequestURI(), request.getRemoteAddr());
            throw new AppException(ResponseCode.E0113);
        }
        return true;
    }

    /**
     * 固定时间比较，避免通过响应耗时差异逐位猜 token
     */
    private boolean equalsConstantTime(String expect, String actual) {
        return MessageDigest.isEqual(expect.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

}
