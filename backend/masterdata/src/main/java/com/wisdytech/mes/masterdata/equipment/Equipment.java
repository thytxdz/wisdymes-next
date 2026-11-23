package com.wisdytech.mes.masterdata.equipment;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.wisdytech.mes.platform.data.AuditableEntity;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.data.JsonbMapTypeHandler;

import java.time.LocalDate;
import java.util.Map;

/**
 * 设备台账，对应表 {@code masterdata.equipment}。挂在哪些工位在 {@code equipment_station}，随设备一起保存；
 * 资产状态的变化记录在 {@code equipment_asset_log}。
 */
@TableName(value = "masterdata.equipment", autoResultMap = true)
class Equipment extends AuditableEntity {

    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String name;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long modelId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String grade;
    private AssetStatus assetStatus;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String assetNo;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String serialNo;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate manufactureDate;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate arrivalDate;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate acceptanceDate;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long workshopId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long envZoneId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long responsibleUserId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long departmentId;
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

    String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    Long getModelId() {
        return modelId;
    }

    void setModelId(Long modelId) {
        this.modelId = modelId;
    }

    String getGrade() {
        return grade;
    }

    void setGrade(String grade) {
        this.grade = grade;
    }

    AssetStatus getAssetStatus() {
        return assetStatus;
    }

    void setAssetStatus(AssetStatus assetStatus) {
        this.assetStatus = assetStatus;
    }

    String getAssetNo() {
        return assetNo;
    }

    void setAssetNo(String assetNo) {
        this.assetNo = assetNo;
    }

    String getSerialNo() {
        return serialNo;
    }

    void setSerialNo(String serialNo) {
        this.serialNo = serialNo;
    }

    LocalDate getManufactureDate() {
        return manufactureDate;
    }

    void setManufactureDate(LocalDate manufactureDate) {
        this.manufactureDate = manufactureDate;
    }

    LocalDate getArrivalDate() {
        return arrivalDate;
    }

    void setArrivalDate(LocalDate arrivalDate) {
        this.arrivalDate = arrivalDate;
    }

    LocalDate getAcceptanceDate() {
        return acceptanceDate;
    }

    void setAcceptanceDate(LocalDate acceptanceDate) {
        this.acceptanceDate = acceptanceDate;
    }

    Long getWorkshopId() {
        return workshopId;
    }

    void setWorkshopId(Long workshopId) {
        this.workshopId = workshopId;
    }

    Long getEnvZoneId() {
        return envZoneId;
    }

    void setEnvZoneId(Long envZoneId) {
        this.envZoneId = envZoneId;
    }

    Long getResponsibleUserId() {
        return responsibleUserId;
    }

    void setResponsibleUserId(Long responsibleUserId) {
        this.responsibleUserId = responsibleUserId;
    }

    Long getDepartmentId() {
        return departmentId;
    }

    void setDepartmentId(Long departmentId) {
        this.departmentId = departmentId;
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
