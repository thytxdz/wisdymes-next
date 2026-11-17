package com.wisdytech.mes.platform.coderule;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 客户改过的编码格式，对应表 {@code platform.code_rule_format}。第一版只有默认格式（condition 为空对象）。
 */
@TableName(value = "platform.code_rule_format", autoResultMap = true)
class CodeRuleFormat extends AuditableEntity {

    private String ruleCode;
    /** 预留：以后按产品或客户选格式时的条件；{} 表示默认格式 */
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> condition;
    private Integer priority;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> format;
    @Version
    private Integer version;

    String getRuleCode() {
        return ruleCode;
    }

    void setRuleCode(String ruleCode) {
        this.ruleCode = ruleCode;
    }

    Map<String, Object> getCondition() {
        return condition;
    }

    void setCondition(Map<String, Object> condition) {
        this.condition = condition;
    }

    Integer getPriority() {
        return priority;
    }

    void setPriority(Integer priority) {
        this.priority = priority;
    }

    Map<String, Object> getFormat() {
        return format;
    }

    void setFormat(Map<String, Object> format) {
        this.format = format;
    }

    Integer getVersion() {
        return version;
    }

    void setVersion(Integer version) {
        this.version = version;
    }
}
