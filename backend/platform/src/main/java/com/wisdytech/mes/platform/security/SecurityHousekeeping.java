package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.SystemConfig;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每天凌晨清理：超过保留天数的登录日志（GDPR：个人数据不能无限期保存）、已经结束的会话的补充信息。
 */
@Component
class SecurityHousekeeping {

    private final JdbcClient jdbc;
    private final SystemConfig config;

    SecurityHousekeeping(JdbcClient jdbc, SystemConfig config) {
        this.jdbc = jdbc;
        this.config = config;
    }

    @Scheduled(cron = "0 17 3 * * *")
    @SchedulerLock(name = "platform.securityHousekeeping")
    void cleanUp() {
        jdbc.sql("delete from platform.login_log where occurred_at < now() - make_interval(days => :days)")
                .param("days", config.integer(SecuritySettings.LOGIN_LOG_RETENTION_DAYS)).update();
        jdbc.sql("""
                        delete from platform.session_info i
                        where not exists (select 1 from platform.spring_session s where s.session_id = i.session_id)""")
                .update();
        jdbc.sql("delete from platform.ended_session where ended_at < now() - interval '30 days'").update();
    }
}
