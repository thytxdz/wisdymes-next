package com.wisdytech.mes.masterdata.material;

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
 * 物料，对应表 {@code masterdata.material}。
 * <p>
 * 主数据表的标准写法：继承 {@link AuditableEntity}（主键 + 审计字段），再加版本号（乐观锁）、
 * 软删除标记和扩展字段 {@code ext}。
 */
@TableName(value = "masterdata.material", autoResultMap = true)
class Material extends AuditableEntity {

    /** 物料编码，启用后不能修改（草稿时可以改），其他模块靠它引用物料。 */
    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String name;
    /**
     * 规格型号。可以清空的字段要加 {@code updateStrategy = ALWAYS}：MyBatis-Plus 默认修改时跳过空值，
     * 不加的话用户把它清空后保存，数据库里还是旧值。
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String spec;
    /** 物料版本（ERP 物料 / 图纸版本，例如 A、B），非必填 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String revision;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private MaterialType materialType;
    /** 物料组；物料类型由它（顶层组）带出 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long groupId;
    /** 计量单位，例如 kg、pcs */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String unit;
    /** 库存默认单位（为空表示用基本单位） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String stockUnit;
    /** BOM 默认单位（为空表示用基本单位） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String bomUnit;
    /** 数据状态：草稿、启用、停用（见 {@link DataStatus}） */
    private DataStatus status;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    /** 扩展字段：实施顾问在界面上加的字段都存在这里（第 7.6 节） */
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

    String getSpec() {
        return spec;
    }

    void setSpec(String spec) {
        this.spec = spec;
    }

    String getRevision() {
        return revision;
    }

    void setRevision(String revision) {
        this.revision = revision;
    }

    Long getGroupId() {
        return groupId;
    }

    void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    MaterialType getMaterialType() {
        return materialType;
    }

    void setMaterialType(MaterialType materialType) {
        this.materialType = materialType;
    }

    String getStockUnit() {
        return stockUnit;
    }

    void setStockUnit(String stockUnit) {
        this.stockUnit = stockUnit;
    }

    String getBomUnit() {
        return bomUnit;
    }

    void setBomUnit(String bomUnit) {
        this.bomUnit = bomUnit;
    }

    String getUnit() {
        return unit;
    }

    void setUnit(String unit) {
        this.unit = unit;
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
