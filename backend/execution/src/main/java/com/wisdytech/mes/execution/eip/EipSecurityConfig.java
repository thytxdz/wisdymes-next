package com.wisdytech.mes.execution.eip;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * EIP 设备接口的访问控制（2026-11-25 第一版）：{@code /eip/v1/events} 不用登录会话和防伪令牌，改为请求头
 * {@code X-EIP-Token} 带一个共享令牌（配置 {@code wisdymes.eip.token}，没配置就不能启动）。
 * <p>
 * 工位终端 {@code /eip/v1/terminal/**} 不在这里：它是浏览器里的页面，用平台的登录会话（会话存在数据库里，
 * mes-server 登录的会话 eip 也认）和防伪令牌，权限 {@code execution.terminal.use}。
 * <p>
 * TODO 按设备或上位机分别发放密钥、可以吊销，和设备接入规范（第 6.6 节）一起做。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "wisdymes.eip.enabled", havingValue = "true")
class EipSecurityConfig {

    static final String HEADER = "X-EIP-Token";

    @Bean
    @Order(1)
    SecurityFilterChain eipFilterChain(HttpSecurity http, @Value("${wisdymes.eip.token:}") String token)
            throws Exception {
        if (token == null || token.isBlank() || token.length() < 16) {
            throw new IllegalStateException(
                    "wisdymes.eip.token（环境变量 WISDYMES_EIP_TOKEN）必须配置，至少 16 个字符");
        }
        byte[] expected = token.getBytes(StandardCharsets.UTF_8);
        // 只管设备事件接口；工位终端 /eip/v1/terminal/** 走平台的登录会话和防伪令牌（SecurityConfig）
        http.securityMatcher("/eip/v1/events")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterBefore(new TokenFilter(expected), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().authenticated());
        return http.build();
    }

    /** 令牌对了就当作"eip"这个调用方 */
    static final class TokenFilter extends OncePerRequestFilter {

        private final byte[] expected;

        TokenFilter(byte[] expected) {
            this.expected = expected;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String given = request.getHeader(HEADER);
            if (given == null || !MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8))) {
                response.setStatus(HttpStatus.UNAUTHORIZED.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding("UTF-8");
                response.getWriter().write("{\"code\":\"execution.eip.unauthorized\",\"message\":\"Missing or wrong "
                        + HEADER + "\"}");
                return;
            }
            SecurityContextHolder.getContext().setAuthentication(new EipCaller());
            chain.doFilter(request, response);
        }
    }

    static final class EipCaller extends AbstractAuthenticationToken {

        EipCaller() {
            super(AuthorityUtils.createAuthorityList("eip"));
            setAuthenticated(true);
        }

        @Override
        public Object getCredentials() {
            return "";
        }

        @Override
        public Object getPrincipal() {
            return "eip";
        }
    }
}
