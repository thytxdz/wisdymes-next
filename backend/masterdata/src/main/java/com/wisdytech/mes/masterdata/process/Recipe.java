package com.wisdytech.mes.masterdata.process;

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
 * 配方表头，对应表 {@code masterdata.recipe}。参数、物料配比、工步是子表，随表头一起整体保存。
 */
@TableName(value = "masterdata.recipe", autoResultMap = true)
class Recipe extends AuditableEntity {

    private RecipeType recipeType;
    private Long materialId;
    private Long operationId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long equipmentModelId;
    private String revision;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate effectiveDate;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String equipmentRecipeCode;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal targetSolidContent;
    private DataStatus status;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    RecipeType getRecipeType() {
        return recipeType;
    }

    void setRecipeType(RecipeType recipeType) {
        this.recipeType = recipeType;
    }

    Long getMaterialId() {
        return materialId;
    }

    void setMaterialId(Long materialId) {
        this.materialId = materialId;
    }

    Long getOperationId() {
        return operationId;
    }

    void setOperationId(Long operationId) {
        this.operationId = operationId;
    }

    Long getEquipmentModelId() {
        return equipmentModelId;
    }

    void setEquipmentModelId(Long equipmentModelId) {
        this.equipmentModelId = equipmentModelId;
    }

    String getRevision() {
        return revision;
    }

    void setRevision(String revision) {
        this.revision = revision;
    }

    LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    void setEffectiveDate(LocalDate effectiveDate) {
        this.effectiveDate = effectiveDate;
    }

    String getEquipmentRecipeCode() {
        return equipmentRecipeCode;
    }

    void setEquipmentRecipeCode(String equipmentRecipeCode) {
        this.equipmentRecipeCode = equipmentRecipeCode;
    }

    BigDecimal getTargetSolidContent() {
        return targetSolidContent;
    }

    void setTargetSolidContent(BigDecimal targetSolidContent) {
        this.targetSolidContent = targetSolidContent;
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
