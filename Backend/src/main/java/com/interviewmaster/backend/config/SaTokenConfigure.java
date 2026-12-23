package com.interviewmaster.backend.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * UIX02-SEC-01：管理端接口统一角色校验。
 *
 * <p>仅拦截 /api/admin/**：未登录抛 NotLoginException（401），非 ADMIN 抛 NotRoleException（403）。
 * 与 AdminService.assertAdmin 服务层校验共同构成双保险，避免仅依赖单个 Controller 注解。</p>
 */
@Configuration
public class SaTokenConfigure implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkRole("ADMIN")))
                .addPathPatterns("/api/admin/**");
    }
}
