package com.wisdytech.mes.platform.role;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 角色，对应表 {@code platform.role}。角色只记录拿到了哪些权限编码（{@code platform.role_permission}），
 * 权限本身由各模块在代码里声明。
 */
@TableName(value = "platform.role", autoResultMap = true)
class Role extends AuditableEntity {

    private String code;
    private String name;
    /** 停用的角色不给用户带来任何权限，但用户和权限的配置保留 */
    private Boolean enabled;
    /** 内置角色（管理员）：不能删除、停用，也不能修改权限 */
    private Boolean builtIn;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    String getCode() {
        return code;
    }

    void setCode(String code) {
        this.code = code;
    }

    String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    Boolean getEnabled() {
        return enabled;
    }

    void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    Boolean getBuiltIn() {
        return builtIn;
    }

    void setBuiltIn(Boolean builtIn) {
        this.builtIn = builtIn;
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
