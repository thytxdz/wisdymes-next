package com.wisdytech.mes.masterdata.bom;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * BOM 表头，对应表 {@code masterdata.bom}。行和替代料是子表，随表头一起整体保存。
 */
@TableName(value = "masterdata.bom", autoResultMap = true)
class Bom extends AuditableEntity {

    private Long materialId;
    private BomUsage usage;
    private String revision;
    private BigDecimal baseQuantity;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String baseUnit;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate effectiveDate;
    private DataStatus status;
    private BomSource source;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    Long getMaterialId() {
        return materialId;
    }

    void setMaterialId(Long materialId) {
        this.materialId = materialId;
    }

    BomUsage getUsage() {
        return usage;
    }

    void setUsage(BomUsage usage) {
        this.usage = usage;
    }

    String getRevision() {
        return revision;
    }

    void setRevision(String revision) {
        this.revision = revision;
    }

    BigDecimal getBaseQuantity() {
        return baseQuantity;
    }

    void setBaseQuantity(BigDecimal baseQuantity) {
        this.baseQuantity = baseQuantity;
    }

    String getBaseUnit() {
        return baseUnit;
    }

    void setBaseUnit(String baseUnit) {
        this.baseUnit = baseUnit;
    }

    LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }

    DataStatus getStatus() {
        return status;
    }

    void setStatus(DataStatus status) {
        this.status = status;
    }

    BomSource getSource() {
        return source;
    }

    void setSource(BomSource source) {
        this.source = source;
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
