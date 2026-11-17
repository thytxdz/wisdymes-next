package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.ConfigGroup;
import com.wisdytech.mes.platform.ConfigItem;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * "登录与安全设置"（2026-11-16 决策，旧系统的密码管理合并到这里）。用系统配置的机制保存，但有自己的页面。
 * 默认值的来由见架构文档的决策记录。
 */
@Configuration(proxyBeanMethods = false)
public class SecuritySettings {

    static final String GROUP = "platform.security";

    public static final String MAX_CONCURRENT_SESSIONS = GROUP + ".session.maxConcurrent";
    public static final String IDLE_TIMEOUT_PC = GROUP + ".session.idleTimeoutPc";
    public static final String IDLE_TIMEOUT_PDA = GROUP + ".session.idleTimeoutPda";
    public static final String PASSWORD_MIN_LENGTH = GROUP + ".password.minLength";
    public static final String PASSWORD_MIN_CHAR_CLASSES = GROUP + ".password.minCharClasses";
    public static final String PASSWORD_EXPIRY_DAYS = GROUP + ".password.expiryDays";
    public static final String PASSWORD_EXPIRY_WARNING_DAYS = GROUP + ".password.expiryWarningDays";
    public static final String PASSWORD_ENFORCEMENT = GROUP + ".password.enforcement";
    public static final String PASSWORD_FORCE_CHANGE_INITIAL = GROUP + ".password.forceChangeInitial";
    public static final String PASSWORD_HISTORY = GROUP + ".password.historyCount";
    public static final String LOCKOUT_MAX_FAILURES = GROUP + ".lockout.maxFailures";
    public static final String LOCKOUT_MINUTES = GROUP + ".lockout.minutes";
    public static final String LOGIN_LOG_RETENTION_DAYS = GROUP + ".log.loginRetentionDays";

    /** 密码不符合当前规则时：强制修改 */
    public static final String ENFORCE = "FORCE";
    /** 密码不符合当前规则时：只提醒 */
    public static final String REMIND = "REMIND";

    @Bean
    ConfigGroup securityConfigGroup() {
        return new ConfigGroup(GROUP, GROUP, true, List.of(
                ConfigItem.integer(MAX_CONCURRENT_SESSIONS, "session", 2, 1, 100),
                ConfigItem.integer(IDLE_TIMEOUT_PC, "session", 30, 5, 1440),
                ConfigItem.integer(IDLE_TIMEOUT_PDA, "session", 720, 5, 1440),
                ConfigItem.integer(PASSWORD_MIN_LENGTH, "password", 8, 1, 64),
                ConfigItem.integer(PASSWORD_MIN_CHAR_CLASSES, "password", 2, 1, 4),
                ConfigItem.integer(PASSWORD_EXPIRY_DAYS, "password", 0, 0, 1000),
                ConfigItem.integer(PASSWORD_EXPIRY_WARNING_DAYS, "password", 7, 0, 365),
                ConfigItem.option(PASSWORD_ENFORCEMENT, "password", ENFORCE, List.of(ENFORCE, REMIND)),
                ConfigItem.bool(PASSWORD_FORCE_CHANGE_INITIAL, "password", true),
                ConfigItem.integer(PASSWORD_HISTORY, "password", 0, 0, 24),
                ConfigItem.integer(LOCKOUT_MAX_FAILURES, "lockout", 5, 0, 100),
                ConfigItem.integer(LOCKOUT_MINUTES, "lockout", 15, 1, 1440),
                ConfigItem.integer(LOGIN_LOG_RETENTION_DAYS, "log", 180, 30, 3650)),
                values -> {
                    int expiry = (Integer) values.get(PASSWORD_EXPIRY_DAYS);
                    int warning = (Integer) values.get(PASSWORD_EXPIRY_WARNING_DAYS);
                    if (expiry > 0 && warning > expiry) {
                        throw new BusinessException("platform.security.warningExceedsExpiry");
                    }
                });
    }

    @Bean
    PermissionGroup securityPermissionGroup() {
        return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }
}
