package com.wisdytech.mes.platform.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * 写登录日志（表 {@code platform.login_log}）。和审计日志分开保存：登录日志里有 IP（GDPR 规定的个人数据），
 * 超过"登录日志保留天数"会被自动删除；审计日志则永久保留、不能删除。
 */
@Component
class LoginLog {

    static final String LOGIN = "LOGIN";
    static final String LOGIN_FAILED = "LOGIN_FAILED";
    static final String LOCKED = "LOCKED";
    static final String LOGOUT = "LOGOUT";
    static final String REPLACED = "REPLACED";
    static final String TERMINATED = "TERMINATED";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    LoginLog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void record(String username, String event, HttpServletRequest request, Map<String, Object> detail) {
        jdbc.sql("""
                        insert into platform.login_log (username, event, ip, client_type, user_agent, detail)
                        values (:username, :event, :ip, :client, :agent, cast(:detail as jsonb))""")
                .param("username", username == null ? "" : username)
                .param("event", event)
                .param("ip", request == null ? null : clientIp(request))
                .param("client", request == null ? null : ClientType.of(request).name())
                .param("agent", request == null ? null : truncate(request.getHeader("User-Agent"), 300))
                .param("detail", detail == null ? null : json.writeValueAsString(detail))
                .update();
    }

    /**
     * 客户端 IP。经过 nginx 时取 X-Forwarded-For 的第一个地址（nginx 要配置成覆盖而不是追加这个请求头，
     * 否则客户端可以伪造）。
     */
    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return truncate(forwarded.split(",")[0].strip(), 64);
        }
        return request.getRemoteAddr();
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
