package com.wisdytech.mes.platform.viewsetting;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 页面设置，对应表 {@code platform.view_setting}。每个用户每个页面一份。
 * <p>
 * 设置的内容由前端定义（查询条件、表格列），后端只负责按用户保存，不解析内容。
 */
@TableName(value = "platform.view_setting", autoResultMap = true)
class ViewSetting extends AuditableEntity {

    private String viewKey;
    private String username;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> settings;

    String getViewKey() {
        return viewKey;
    }

    void setViewKey(String viewKey) {
        this.viewKey = viewKey;
    }

    String getUsername() {
        return username;
    }

    void setUsername(String username) {
        this.username = username;
    }

    Map<String, Object> getSettings() {
        return settings;
    }

    void setSettings(Map<String, Object> settings) {
        this.settings = settings;
    }
}
