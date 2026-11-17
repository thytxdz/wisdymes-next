package com.wisdytech.mes.platform.dict;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.util.Map;

/**
 * 业务字典的一个值，对应表 {@code platform.dict_value}。
 */
@TableName(value = "platform.dict_value", autoResultMap = true)
class DictValue extends AuditableEntity {

    private String dictCode;
    /** 编码：草稿时可以改，启用后不能改（历史数据里存的是编码） */
    private String code;
    /** 各语言的显示名称 */
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    private Integer sortOrder;
    private DataStatus status;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    String getDictCode() {
        return dictCode;
    }

    void setDictCode(String dictCode) {
        this.dictCode = dictCode;
    }

    String getCode() {
        return code;
    }

    void setCode(String code) {
        this.code = code;
    }

    Map<String, Object> getNames() {
        return names;
    }

    void setNames(Map<String, Object> names) {
        this.names = names;
    }

    Integer getSortOrder() {
        return sortOrder;
    }

    void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    DataStatus getStatus() {
        return status;
    }

    void setStatus(DataStatus status) {
        this.status = status;
    }

    String getRemark() {
        return remark;
    }

    void setRemark(String remark) {
        this.remark = remark;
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
