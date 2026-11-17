package com.wisdytech.mes.platform.usage;

import com.wisdytech.mes.platform.PermissionGroup;
import com.wisdytech.mes.platform.SiteProfile;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 页面使用统计（匿名，2026-11-16 决策）：只统计每个页面每天被打开多少次，<b>不记录是谁打开的</b>。
 * 欧洲（尤其德国）记录员工个人的页面访问轨迹属于员工行为监控，所以不做个人轨迹。
 * <p>
 * 日期按工厂时区算。不按角色或组织细分：人数很少的组织，按组织统计的数字也能反推出是谁。
 */
@RestController
@RequestMapping("/api/platform/page-usage")
class PageUsageController {

    static final String GROUP = "platform.pageUsage";
    static final String READ = GROUP + ".read";

    private final JdbcClient jdbc;
    private final SiteProfile site;

    PageUsageController(JdbcClient jdbc, SiteProfile site) {
        this.jdbc = jdbc;
        this.site = site;
    }

    /** @param pageKey 页面标识，前端用菜单编码，例如 masterdata.material */
    record PageView(@NotBlank @Pattern(regexp = "^[a-z][a-zA-Z0-9._-]{0,99}$") String pageKey) {
    }

    /**
     * @param views    统计期间被打开的总次数
     * @param lastDay  最近一次被打开的日期
     */
    record PageUsage(String pageKey, long views, LocalDate lastDay) {
    }

    /** 每次打开页面时前端调用一次。任何登录用户都可以调用，不记录是谁。 */
    @PostMapping("/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void view(@Valid @RequestBody PageView view) {
        LocalDate today = LocalDate.now(site.current().timeZone());
        jdbc.sql("""
                        insert into platform.page_view_daily (day, page_key, views) values (:day, :page, 1)
                        on conflict (day, page_key) do update set views = page_view_daily.views + 1""")
                .param("day", today).param("page", view.pageKey()).update();
    }

    /** 最近 N 天每个页面的打开次数，多的排在前面。从没被打开过的页面不在结果里（前端对照菜单找出来）。 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<PageUsage> usage(@RequestParam(defaultValue = "30") @Min(1) @Max(400) int days) {
        LocalDate from = LocalDate.now(site.current().timeZone()).minusDays(days - 1L);
        return jdbc.sql("""
                        select page_key, sum(views) as views, max(day) as last_day
                        from platform.page_view_daily where day >= :from
                        group by page_key order by views desc, page_key""")
                .param("from", from)
                .query((rs, n) -> new PageUsage(rs.getString("page_key"), rs.getLong("views"),
                        rs.getObject("last_day", LocalDate.class)))
                .list();
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup pageUsagePermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ));
        }
    }
}
