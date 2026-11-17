package com.wisdytech.mes.platform.user;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 用户管理看到的用户，对应表 {@code platform.user_account}。
 * <p>
 * 和登录用的 {@code security.UserAccount} 是同一张表：登录只关心密码、锁定这些字段，用户管理只关心资料。
 * 密码由 {@code PasswordService} 修改，这里不读也不写密码。
 */
@TableName(value = "platform.user_account", autoResultMap = true)
class User extends AuditableEntity {

    /** 登录名，一律小写，创建后不能修改（审计字段里记录的就是它） */
    private String username;
    private String displayName;
    /** 新建时先放一个不能登录的占位值，同一个事务里马上由 PasswordService 设置真正的密码 */
    private String passwordHash;
    /** 所属组织，可以为空（不管理组织架构的客户可以不填） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long orgUnitId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String email;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String phone;
    private Boolean enabled;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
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

    Long getOrgUnitId() {
        return orgUnitId;
    }

    void setOrgUnitId(Long orgUnitId) {
        this.orgUnitId = orgUnitId;
    }

    String getEmail() {
        return email;
    }

    void setEmail(String email) {
        this.email = email;
    }

    String getPhone() {
        return phone;
    }

    void setPhone(String phone) {
        this.phone = phone;
    }

    Boolean getEnabled() {
        return enabled;
    }

    void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    String getRemark() {
        return remark;
    }

    void setRemark(String remark) {
        this.remark = remark;
    }

    Map<String, Object> getExt() {
        return ext;
    }

    void setExt(Map<String, Object> ext) {
        this.ext = ext;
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
