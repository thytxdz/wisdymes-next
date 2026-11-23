package com.wisdytech.mes.masterdata.envzone;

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
 * 区域（环境区），对应表 {@code masterdata.env_zone}。环境标准的上下限可以不填（不检查这一项），所以都允许清空。
 */
@TableName(value = "masterdata.env_zone", autoResultMap = true)
class EnvZone extends AuditableEntity {

    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String name;
    private Long siteId;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal dewPointMin;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal dewPointMax;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal temperatureMin;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal temperatureMax;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal humidityMin;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal humidityMax;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal particleMax;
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
    Long getSiteId() {
        return siteId;
    }

    void setSiteId(Long siteId) {
        this.siteId = siteId;
    }
    BigDecimal getDewPointMin() {
        return dewPointMin;
    }

    void setDewPointMin(BigDecimal dewPointMin) {
        this.dewPointMin = dewPointMin;
    }
    BigDecimal getDewPointMax() {
        return dewPointMax;
    }

    void setDewPointMax(BigDecimal dewPointMax) {
        this.dewPointMax = dewPointMax;
    }
    BigDecimal getTemperatureMin() {
        return temperatureMin;
    }

    void setTemperatureMin(BigDecimal temperatureMin) {
        this.temperatureMin = temperatureMin;
    }
    BigDecimal getTemperatureMax() {
        return temperatureMax;
    }

    void setTemperatureMax(BigDecimal temperatureMax) {
        this.temperatureMax = temperatureMax;
    }
    BigDecimal getHumidityMin() {
        return humidityMin;
    }

    void setHumidityMin(BigDecimal humidityMin) {
        this.humidityMin = humidityMin;
    }
    BigDecimal getHumidityMax() {
        return humidityMax;
    }

    void setHumidityMax(BigDecimal humidityMax) {
        this.humidityMax = humidityMax;
    }

    BigDecimal getParticleMax() {
        return particleMax;
    }

    void setParticleMax(BigDecimal particleMax) {
        this.particleMax = particleMax;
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
