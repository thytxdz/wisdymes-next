package com.wisdytech.mes.platform.security;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;

import java.time.OffsetDateTime;

/**
 * 用户账号。用户名一律小写，创建后不能修改，其他模块的审计字段里记录的就是用户名。
 */
@TableName("platform.user_account")
class UserAccount extends AuditableEntity {

    private String username;
    private String displayName;
    private String passwordHash;
    /** 用户自己选的语言，例如 zh-CN；为空时使用工厂默认语言。 */
    private String locale;
    private Boolean enabled;
    /** 为真时，登录后必须先修改密码才能使用系统（默认管理员、管理员重置过密码的用户）。 */
    private Boolean mustChangePassword;
    /** 连续输错密码的次数 */
    private Integer failedAttempts;
    /** 被锁定到什么时候，为空表示没有锁定 */
    private OffsetDateTime lockedUntil;
    private OffsetDateTime passwordChangedAt;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    String getUsername() {
        return username;
    }

    void setUsername(String username) {
        this.username = username;
    }

    String getDisplayName() {
        return displayName;
    }

    void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    String getPasswordHash() {
        return passwordHash;
    }

    void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    String getLocale() {
        return locale;
    }

    void setLocale(String locale) {
        this.locale = locale;
    }

    Boolean getEnabled() {
        return enabled;
    }

    void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    Boolean getMustChangePassword() {
        return mustChangePassword;
    }

    void setMustChangePassword(Boolean mustChangePassword) {
        this.mustChangePassword = mustChangePassword;
    }

    Integer getFailedAttempts() {
        return failedAttempts;
    }

    OffsetDateTime getLockedUntil() {
        return lockedUntil;
    }

    OffsetDateTime getPasswordChangedAt() {
        return passwordChangedAt;
    }

    Integer getVersion() {
        return version;
    }

    void setVersion(Integer version) {
        this.version = version;
    }

    Boolean getDeleted() {
        return deleted;
    }

    void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
