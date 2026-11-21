package com.wisdytech.mes.masterdata.envzone;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.wisdytech.mes.platform.data.AuditableEntity;
import java.time.OffsetDateTime;

/**
 * 区域覆盖的一个工位（带有效期），对应表 {@code masterdata.env_zone_station}。这是历史记录，没有版本号和软删除。
 */
@TableName(value = "masterdata.env_zone_station", autoResultMap = true)
class EnvZoneStation extends AuditableEntity {

    private Long zoneId;
    private Long stationId;
    private OffsetDateTime validFrom;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private OffsetDateTime validTo;

    Long getZoneId() {
        return zoneId;
    }

    void setZoneId(Long zoneId) {
        this.zoneId = zoneId;
    }
    Long getStationId() {
        return stationId;
    }

    void setStationId(Long stationId) {
        this.stationId = stationId;
    }
    OffsetDateTime getValidFrom() {
        return validFrom;
    }

    void setValidFrom(OffsetDateTime validFrom) {
        this.validFrom = validFrom;
    }
    OffsetDateTime getValidTo() {
        return validTo;
    }

    void setValidTo(OffsetDateTime validTo) {
        this.validTo = validTo;
    }
}
