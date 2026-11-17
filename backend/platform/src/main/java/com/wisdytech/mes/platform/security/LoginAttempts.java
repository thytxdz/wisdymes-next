package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.SystemConfig;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 连续输错密码锁定账号（规则在"登录与安全设置"里配置）。
 * <p>
 * 和旧系统"过零点才解锁"不同：锁定固定的分钟数后自动解锁，管理员也可以在用户管理里手动解锁。
 * 计数直接在数据库里加一（{@code failed_attempts + 1}），多个实例同时处理登录也不会数错。
 */
@Component
public class LoginAttempts {

    private final JdbcClient jdbc;
    private final SystemConfig config;
    private final LoginLog loginLog;

    LoginAttempts(JdbcClient jdbc, SystemConfig config, LoginLog loginLog) {
        this.jdbc = jdbc;
        this.config = config;
        this.loginLog = loginLog;
    }

    /** 还要锁定几分钟（向上取整）；没有锁定时返回 0。 */
    long lockedMinutes(UserAccount account) {
        OffsetDateTime until = account.getLockedUntil();
        if (until == null || !until.isAfter(OffsetDateTime.now())) {
            return 0;
        }
        long seconds = Duration.between(OffsetDateTime.now(), until).toSeconds();
        return Math.max(1, (seconds + 59) / 60);
    }

    /**
     * 记一次输错。达到上限时锁定账号。
     *
     * @return 这次输错之后被锁定了几分钟；没有锁定返回 0
     */
    long failed(UserAccount account, HttpServletRequest request) {
        int max = config.integer(SecuritySettings.LOCKOUT_MAX_FAILURES);
        if (max <= 0) {
            return 0;
        }
        int attempts = jdbc.sql("""
                        update platform.user_account set failed_attempts = failed_attempts + 1
                        where id = :id returning failed_attempts""")
                .param("id", account.getId()).query(Integer.class).single();
        if (attempts < max) {
            return 0;
        }
        int minutes = config.integer(SecuritySettings.LOCKOUT_MINUTES);
        jdbc.sql("""
                        update platform.user_account
                        set failed_attempts = 0, locked_until = now() + make_interval(mins => :minutes)
                        where id = :id""")
                .param("minutes", minutes).param("id", account.getId()).update();
        loginLog.record(account.getUsername(), LoginLog.LOCKED, request, Map.of("minutes", minutes));
        return minutes;
    }

    void succeeded(long userId) {
        jdbc.sql("update platform.user_account set failed_attempts = 0, locked_until = null where id = :id")
                .param("id", userId).update();
    }

    /** 管理员手动解锁。 */
    public void unlock(long userId) {
        succeeded(userId);
    }
}
