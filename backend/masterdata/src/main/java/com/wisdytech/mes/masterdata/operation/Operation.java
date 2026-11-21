package com.wisdytech.mes.masterdata.operation;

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
 * 工序，对应表 {@code masterdata.operation}。
 */
@TableName(value = "masterdata.operation", autoResultMap = true)
class Operation extends AuditableEntity {

    private String code;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long areaId;
    private Polarity polarity;
    private Boolean reportPoint;
    private Boolean codingPoint;
    private Integer sortOrder;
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

    Long getAreaId() {
        return areaId;
    }

    void setAreaId(Long areaId) {
        this.areaId = areaId;
    }

    Polarity getPolarity() {
        return polarity;
    }

    void setPolarity(Polarity polarity) {
        this.polarity = polarity;
    }

    Boolean getReportPoint() {
        return reportPoint;
    }

    void setReportPoint(Boolean reportPoint) {
        this.reportPoint = reportPoint;
    }

    Boolean getCodingPoint() {
        return codingPoint;
    }

    void setCodingPoint(Boolean codingPoint) {
        this.codingPoint = codingPoint;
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
