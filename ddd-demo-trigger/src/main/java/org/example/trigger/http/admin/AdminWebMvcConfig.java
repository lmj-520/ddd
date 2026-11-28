package org.example.trigger.http.admin;

import jakarta.annotation.Resource;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 管理端 Web 配置：注册管理接口鉴权拦截器
 * <p>
 * 拦截器是横切的：一处注册，所有 /admin/** 接口自动受保护，
 * 以后新增管理接口（改商品、改用户）不需要重复写鉴权代码。
 * </p>
 */
@Configuration
public class AdminWebMvcConfig implements WebMvcConfigurer {

    @Resource
    private AdminAuthInterceptor adminAuthInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminAuthInterceptor).addPathPatterns("/admin/**");
    }

}
