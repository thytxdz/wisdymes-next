package com.wisdytech.mes.platform.dict;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 系统字典值改过的显示名称，对应表 {@code platform.dict_label_override}。恢复默认就是删掉这一行。
 */
@TableName(value = "platform.dict_label_override", autoResultMap = true)
class DictLabelOverride extends AuditableEntity {

    private String dictCode;
    private String value;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    @Version
    private Integer version;

    String getDictCode() {
        return dictCode;
    }

    void setDictCode(String dictCode) {
        this.dictCode = dictCode;
    }

    String getValue() {
        return value;
    }

    void setValue(String value) {
        this.value = value;
    }

    Map<String, Object> getNames() {
        return names;
    }

    void setNames(Map<String, Object> names) {
        this.names = names;
    }

    Integer getVersion() {
        return version;
    }

    void setVersion(Integer version) {
        this.version = version;
    }
}
