package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.SystemConfig;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 密码规则和修改密码（规则在"登录与安全设置"里配置）。
 * <ul>
 *   <li>最短长度（最长统一 64 位）、至少包含几类字符（数字、大写字母、小写字母、特殊字符）；</li>
 *   <li>不能和原密码相同，也不能和最近 N 次用过的密码相同；</li>
 *   <li>有效期：过期后登录时必须先修改；到期前 N 天开始提醒。</li>
 * </ul>
 * 用户管理（管理员重置密码）也通过这里改密码，所以是平台模块内公开的类。
 */
@Service
public class PasswordService {

    static final int MAX_LENGTH = 64;

    private final SystemConfig config;
    private final PasswordEncoder encoder;
    private final JdbcClient jdbc;

    PasswordService(SystemConfig config, PasswordEncoder encoder, JdbcClient jdbc) {
        this.config = config;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    /** 密码是否符合当前的长度和字符类别规则。登录时用它判断旧密码是否还符合规则。 */
    public boolean meetsRules(String password) {
        return password.length() >= config.integer(SecuritySettings.PASSWORD_MIN_LENGTH)
                && password.length() <= MAX_LENGTH
                && charClasses(password) >= config.integer(SecuritySettings.PASSWORD_MIN_CHAR_CLASSES);
    }

    /** 不符合长度和字符类别规则时抛出错误，提示里写明当前的规则。 */
    public void checkRules(String password) {
        if (!meetsRules(password)) {
            throw new BusinessException("platform.auth.passwordTooWeak",
                    config.integer(SecuritySettings.PASSWORD_MIN_LENGTH),
                    config.integer(SecuritySettings.PASSWORD_MIN_CHAR_CLASSES));
        }
    }

    /** 用户自己修改密码（已经核对过原密码）。 */
    @Transactional
    void change(long userId, String currentPassword, String newPassword) {
        checkRules(newPassword);
        if (newPassword.equals(currentPassword)) {
            throw new BusinessException("platform.auth.passwordUnchanged");
        }
        int history = config.integer(SecuritySettings.PASSWORD_HISTORY);
        if (history > 0) {
            List<String> recent = jdbc.sql("""
                            select password_hash from platform.password_history
                            where user_id = :id order by created_at desc, id desc limit :n""")
                    .param("id", userId).param("n", history).query(String.class).list();
            if (recent.stream().anyMatch(hash -> encoder.matches(newPassword, hash))) {
                throw new BusinessException("platform.auth.passwordReused", history);
            }
        }
        save(userId, newPassword, false);
    }

    /**
     * 管理员给用户设置新密码（新建用户、重置密码）。按设置决定用户下次登录时是否必须先改密码；同时解除锁定。
     */
    @Transactional
    public void setByAdmin(long userId, String newPassword) {
        checkRules(newPassword);
        save(userId, newPassword, config.bool(SecuritySettings.PASSWORD_FORCE_CHANGE_INITIAL));
    }

    /** 密码已经过期（有效期设为 0 表示永不过期）。 */
    boolean expired(OffsetDateTime changedAt) {
        int days = config.integer(SecuritySettings.PASSWORD_EXPIRY_DAYS);
        return days > 0 && changedAt.plusDays(days).isBefore(OffsetDateTime.now());
    }

    /** 还有几天过期；不用提醒（没设有效期，或者离过期还远）时返回 null。 */
    Integer daysUntilExpiry(OffsetDateTime changedAt) {
        int days = config.integer(SecuritySettings.PASSWORD_EXPIRY_DAYS);
        if (days <= 0) {
            return null;
        }
        long left = Duration.between(OffsetDateTime.now(), changedAt.plusDays(days)).toDays();
        return left <= config.integer(SecuritySettings.PASSWORD_EXPIRY_WARNING_DAYS) ? (int) Math.max(left, 0) : null;
    }

    private void save(long userId, String newPassword, boolean mustChange) {
        String hash = encoder.encode(newPassword);
        jdbc.sql("""
                        update platform.user_account
                        set password_hash = :hash, password_changed_at = now(), must_change_password = :mustChange,
                            failed_attempts = 0, locked_until = null, version = version + 1
                        where id = :id""")
                .param("hash", hash).param("mustChange", mustChange).param("id", userId).update();
        jdbc.sql("insert into platform.password_history (user_id, password_hash) values (:id, :hash)")
                .param("id", userId).param("hash", hash).update();
    }

    private static int charClasses(String password) {
        boolean digit = false;
        boolean upper = false;
        boolean lower = false;
        boolean other = false;
        for (char c : password.toCharArray()) {
            if (Character.isDigit(c)) {
                digit = true;
            } else if (Character.isUpperCase(c)) {
                upper = true;
            } else if (Character.isLowerCase(c)) {
                lower = true;
            } else {
                other = true;
            }
        }
        return (digit ? 1 : 0) + (upper ? 1 : 0) + (lower ? 1 : 0) + (other ? 1 : 0);
    }
}
