package com.wisdytech.mes.platform.site;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 工厂信息，对应表 {@code platform.site}。只有一行（主键固定为 1），由数据库脚本创建，只能修改，不能新增和删除。
 */
@TableName(value = "platform.site", autoResultMap = true)
class Site extends AuditableEntity {

    static final long ID = 1L;

    private String code;
    private String name;
    /** IANA 时区名称，例如 Europe/Berlin */
    private String timeZone;
    /** 语言标签，例如 zh-CN、en-US */
    private String defaultLocale;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String country;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String address;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;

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

    String getTimeZone() {
        return timeZone;
    }

    void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    String getDefaultLocale() {
        return defaultLocale;
    }

    void setDefaultLocale(String defaultLocale) {
        this.defaultLocale = defaultLocale;
    }

    String getCountry() {
        return country;
    }

    void setCountry(String country) {
        this.country = country;
    }

    String getAddress() {
        return address;
    }

    void setAddress(String address) {
        this.address = address;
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
}
