package com.wisdytech.mes.masterdata.route;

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
 * 工艺流程，对应表 {@code masterdata.route}。线和步骤是子表，随流程一起整体保存（只有草稿能改）。
 */
@TableName(value = "masterdata.route", autoResultMap = true)
class Route extends AuditableEntity {

    private Long productId;
    private String revision;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> names;
    private DataStatus status;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    @TableField(typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> ext;
    @Version
    private Integer version;
    @TableLogic(value = "false", delval = "true")
    private Boolean deleted;

    Long getProductId() {
        return productId;
    }

    void setProductId(Long productId) {
        this.productId = productId;
    }

    String getRevision() {
        return revision;
    }

    void setRevision(String revision) {
        this.revision = revision;
    }

    Map<String, Object> getNames() {
        return names;
    }

    void setNames(Map<String, Object> names) {
        this.names = names;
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
