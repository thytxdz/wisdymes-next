package com.wisdytech.mes.masterdata.plant;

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
 * 工厂结构的一个节点，对应表 {@code masterdata.plant_unit}：厂区、工段、产线、工位、车间都在这张表里，
 * 用 {@link PlantUnitKind} 区分。只对某种节点有意义的字段（产线类型、厂区地址、工位所在车间），
 * 其他节点保存为空。
 */
@TableName(value = "masterdata.plant_unit", autoResultMap = true)
class PlantUnit extends AuditableEntity {

    private PlantUnitKind kind;
    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String name;
    private Long parentId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long workshopId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long operationId;
    private Integer sortOrder;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LineType lineType;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String address;
    private DataStatus status;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    PlantUnitKind getKind() {
        return kind;
    }

    void setKind(PlantUnitKind kind) {
        this.kind = kind;
    }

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

    Long getParentId() {
        return parentId;
    }

    void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    Long getWorkshopId() {
        return workshopId;
    }

    void setWorkshopId(Long workshopId) {
        this.workshopId = workshopId;
    }

    /** 工位做的工序（只有工位有）。 */
    Long getOperationId() {
        return operationId;
    }

    void setOperationId(Long operationId) {
        this.operationId = operationId;
    }

    Integer getSortOrder() {
        return sortOrder;
    }

    void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    LineType getLineType() {
        return lineType;
    }

    void setLineType(LineType lineType) {
        this.lineType = lineType;
    }

    String getAddress() {
        return address;
    }

    void setAddress(String address) {
        this.address = address;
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
