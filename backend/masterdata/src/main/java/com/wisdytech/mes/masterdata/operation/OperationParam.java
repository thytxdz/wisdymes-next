package com.wisdytech.mes.masterdata.operation;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;
import java.util.Map;

/**
 * 工序参数，对应表 {@code masterdata.operation_param}。随工序一起保存，没有自己的版本号。
 */
@TableName(value = "masterdata.operation_param", autoResultMap = true)
class OperationParam extends AuditableEntity {

    private Long operationId;
    private ParamType paramType;
    private String code;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    private ParamDataType dataType;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String unit;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer decimals;
    private Boolean required;
    private Boolean judge;
    private Boolean spc;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private ParamSource source;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private CollectMode collectMode;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String settingCode;
    private Boolean special;
    private Integer sortOrder;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;

    Long getOperationId() {
        return operationId;
    }

    void setOperationId(Long operationId) {
        this.operationId = operationId;
    }

    ParamType getParamType() {
        return paramType;
    }

    void setParamType(ParamType paramType) {
        this.paramType = paramType;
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

    ParamDataType getDataType() {
        return dataType;
    }

    void setDataType(ParamDataType dataType) {
        this.dataType = dataType;
    }

    String getUnit() {
        return unit;
    }

    void setUnit(String unit) {
        this.unit = unit;
    }

    Integer getDecimals() {
        return decimals;
    }

    void setDecimals(Integer decimals) {
        this.decimals = decimals;
    }

    Boolean getRequired() {
        return required;
    }

    void setRequired(Boolean required) {
        this.required = required;
    }

    Boolean getJudge() {
        return judge;
    }

    void setJudge(Boolean judge) {
        this.judge = judge;
    }

    Boolean getSpc() {
        return spc;
    }

    void setSpc(Boolean spc) {
        this.spc = spc;
    }

    ParamSource getSource() {
        return source;
    }

    void setSource(ParamSource source) {
        this.source = source;
    }

    CollectMode getCollectMode() {
        return collectMode;
    }

    void setCollectMode(CollectMode collectMode) {
        this.collectMode = collectMode;
    }

    String getSettingCode() {
        return settingCode;
    }

    void setSettingCode(String settingCode) {
        this.settingCode = settingCode;
    }

    Integer getSortOrder() {
        return sortOrder;
    }

    void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    Boolean getSpecial() {
        return special;
    }

    void setSpecial(Boolean special) {
        this.special = special;
    }

    String getRemark() {
        return remark;
    }

    void setRemark(String remark) {
        this.remark = remark;
    }
}
