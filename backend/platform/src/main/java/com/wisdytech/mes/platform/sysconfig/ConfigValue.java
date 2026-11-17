package com.wisdytech.mes.platform.sysconfig;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 客户改过的一个配置值，对应表 {@code platform.config_value}。
 */
@TableName(value = "platform.config_value", autoResultMap = true)
class ConfigValue extends AuditableEntity {

    static final String VALUE = "v";

    private String configKey;
    /** 值包在 {"v": 值} 里，方便用通用的 JSONB 转换保存布尔、数字和文本 */
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> value;
    @Version
    private Integer version;

    String getConfigKey() {
        return configKey;
    }

    void setConfigKey(String configKey) {
        this.configKey = configKey;
    }

    Map<String, Object> getValue() {
        return value;
    }

    void setValue(Map<String, Object> value) {
        this.value = value;
    }

    Integer getVersion() {
        return version;
    }

    void setVersion(Integer version) {
        this.version = version;
    }
}
