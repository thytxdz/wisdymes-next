package com.wisdytech.mes.masterdata.uom;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 计量单位，对应表 {@code masterdata.uom}。
 */
@TableName(value = "masterdata.uom", autoResultMap = true)
class Uom extends AuditableEntity {

    private String code;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private UomCategory category;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal factor;
    private Integer decimals;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String standardCode;
    private DataStatus status;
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

    Map<String, Object> getNames() {
        return names;
    }

    void setNames(Map<String, Object> names) {
        this.names = names;
    }

    UomCategory getCategory() {
        return category;
    }

    void setCategory(UomCategory category) {
        this.category = category;
    }

    BigDecimal getFactor() {
        return factor;
    }

    void setFactor(BigDecimal factor) {
        this.factor = factor;
    }

    Integer getDecimals() {
        return decimals;
    }

    void setDecimals(Integer decimals) {
        this.decimals = decimals;
    }

    String getStandardCode() {
        return standardCode;
    }

    void setStandardCode(String standardCode) {
        this.standardCode = standardCode;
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
