package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 必须修改密码的用户（例如用默认密码登录的管理员），在改密码之前只能调用 /api/auth/ 下的接口。
 * 只靠前端跳转页面拦不住直接调接口，所以后端也要拦。
 */
@Configuration(proxyBeanMethods = false)
class PasswordChangeGuard implements WebMvcConfigurer, HandlerInterceptor {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**").excludePathPatterns("/api/auth/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof SignedInUser user && user.mustChangePassword()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.mustChangePassword");
        }
        return true;
    }
}
