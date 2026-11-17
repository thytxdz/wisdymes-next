package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.PermissionGroup;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 登录日志查询：登录成功、失败、锁定、退出、被挤下线、被强制下线。超过保留天数的会被自动删除。
 */
@RestController
@RequestMapping("/api/platform/login-logs")
class LoginLogController {

    static final String GROUP = "platform.loginLog";
    static final String READ = GROUP + ".read";

    private final JdbcClient jdbc;

    LoginLogController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param username 用户名（模糊）
     * @param event    事件：LOGIN、LOGIN_FAILED、LOCKED、LOGOUT、REPLACED、TERMINATED
     * @param from     开始时间（含）
     * @param to       结束时间（不含）
     */
    record LoginLogSearch(String username, String event, String ip,
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                          @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                          @Min(1) Integer page, @Min(1) @Max(500) Integer size) {
        LoginLogSearch {
            page = page == null ? 1 : page;
            size = size == null ? 50 : size;
        }
    }

    record LoginLogView(long id, OffsetDateTime occurredAt, String username, String event, String ip,
                        String clientType, String userAgent) {
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    PageResult<LoginLogView> search(@Valid @ParameterObject @ModelAttribute LoginLogSearch search) {
        List<String> where = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        if (StringUtils.hasText(search.username())) {
            where.add("username like :username");
            params.put("username", "%" + search.username().strip().toLowerCase() + "%");
        }
        if (StringUtils.hasText(search.event())) {
            where.add("event = :event");
            params.put("event", search.event());
        }
        if (StringUtils.hasText(search.ip())) {
            where.add("ip like :ip");
            params.put("ip", "%" + search.ip().strip() + "%");
        }
        if (search.from() != null) {
            where.add("occurred_at >= :from");
            params.put("from", search.from());
        }
        if (search.to() != null) {
            where.add("occurred_at < :to");
            params.put("to", search.to());
        }
        // 条件只由上面固定的片段拼成，值全部用参数传入
        String filter = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        long total = jdbc.sql("select count(*) from platform.login_log" + filter).params(params)
                .query(Long.class).single();
        List<LoginLogView> items = jdbc.sql("""
                        select id, occurred_at, username, event, ip, client_type, user_agent
                        from platform.login_log""" + filter + " order by occurred_at desc, id desc limit :limit offset :offset")
                .params(params).param("limit", search.size()).param("offset", (search.page() - 1L) * search.size())
                .query((rs, n) -> new LoginLogView(rs.getLong("id"), rs.getObject("occurred_at", OffsetDateTime.class),
                        rs.getString("username"), rs.getString("event"), rs.getString("ip"),
                        rs.getString("client_type"), rs.getString("user_agent")))
                .list();
        return new PageResult<>(items, total, search.page(), search.size());
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup loginLogPermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ));
        }
    }
}
