package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.web.ApiError;
import com.wisdytech.mes.platform.web.ErrorMessages;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.servlet.LocaleResolver;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * 登录和权限（第 8.1 节）。
 * <ul>
 *   <li>会话存在数据库里（Spring Session JDBC），任何一个实例都能处理同一个用户的请求（C16）。</li>
 *   <li>浏览器用会话 Cookie；防跨站请求伪造用 XSRF-TOKEN Cookie，前端每次修改请求带上 X-XSRF-TOKEN 请求头。</li>
 *   <li>接口权限在 Controller 方法上用 {@code @PreAuthorize("hasAuthority('模块.对象.动作')")} 声明。</li>
 *   <li>每个请求都按数据库刷新权限（{@link PermissionRefreshFilter}），改了权限立即生效。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ErrorMessages messages, LocaleResolver locales,
                                            JsonMapper json, SecurityContextRepository contextRepository,
                                            AccountService accounts, SessionRegistry sessions,
                                            LoginLog loginLog) {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.spa())
                .securityContext(context -> context.securityContextRepository(contextRepository))
                .addFilterAfter(new PermissionRefreshFilter(accounts), SecurityContextHolderFilter.class)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .addLogoutHandler((request, response, auth) -> {
                            if (auth != null) {
                                loginLog.record(auth.getName(), LoginLog.LOGOUT, request, null);
                            }
                            if (request.getSession(false) != null) {
                                sessions.loggedOut(request.getSession(false).getId());
                            }
                        })
                        .logoutSuccessHandler((request, response, auth) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value())))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, e) -> write(response, json,
                                HttpStatus.UNAUTHORIZED, messages, locales, request, unauthenticatedCode(request, sessions)))
                        .accessDeniedHandler((request, response, e) -> write(response, json,
                                HttpStatus.FORBIDDEN, messages, locales, request,
                                e instanceof CsrfException ? "platform.auth.csrfInvalid" : "platform.auth.forbidden")));
        return http.build();
    }

    /**
     * 没有登录时告诉用户原因：被挤下线（同一账号在别处登录）、被管理员强制下线、长时间没有操作，或者根本没登录。
     */
    private static String unauthenticatedCode(HttpServletRequest request, SessionRegistry sessions) {
        String sessionId = request.getRequestedSessionId();
        if (sessionId == null || request.isRequestedSessionIdValid()) {
            return "platform.auth.unauthenticated";
        }
        String reason = sessions.endedReason(sessionId);
        if (SessionRegistry.REPLACED.equals(reason)) {
            return "platform.auth.sessionReplaced";
        }
        if (SessionRegistry.TERMINATED.equals(reason)) {
            return "platform.auth.sessionTerminated";
        }
        return "platform.auth.sessionExpired";
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // 默认用 BCrypt；密码哈希带算法前缀，以后换成 Argon2 时旧密码照样能验证
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AccountService accounts, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(accounts);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    private static void write(HttpServletResponse response, JsonMapper json, HttpStatus status,
                              ErrorMessages messages, LocaleResolver locales, HttpServletRequest request,
                              String code) throws IOException {
        ApiError error = messages.error(locales.resolveLocale(request), code);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getOutputStream(), error);
    }
}
