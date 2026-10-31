package com.wisdytech.mes;

import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

/**
 * 测试请求的辅助方法。
 */
public final class TestRequests {

    private TestRequests() {
    }

    /**
     * 像浏览器一样带上防伪令牌：Cookie 和请求头里放同一个值。
     * <p>
     * 不要用 Spring Security 测试包自带的 {@code csrf()}：它会把整个应用的防伪令牌存储方式换掉，
     * 导致之后运行的真实登录测试失败，而且失败与否取决于测试的执行顺序，很难排查。
     */
    public static RequestPostProcessor xsrf() {
        return request -> {
            String token = UUID.randomUUID().toString();
            request.setCookies(new Cookie("XSRF-TOKEN", token));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }
}
