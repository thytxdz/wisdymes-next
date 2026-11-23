package com.wisdytech.mes.masterdata.envzone;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 区域接口的入参和出参。
 */
final class EnvZoneDtos {

    static final String CODE_PATTERN = "^[A-Za-z0-9._-]+$";

    private EnvZoneDtos() {
    }

    /**
     * 区域一般只有几个到几十个，接口一次全部返回。
     *
     * @param stationCount 现在覆盖的工位数（有效期还没结束的）
     */
    record EnvZoneView(long id, String code, String name, long siteId, String siteName, Limits limits,
                       DataStatus status, List<String> missing, int stationCount, String remark, Map<String, Object> ext, int version,
                       String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * 环境标准。每一项的上下限都可以不填，不填就不检查这一项。
     *
     * @param dewPointMin    露点下限（℃）
     * @param temperatureMin 温度下限（℃）
     * @param humidityMin    相对湿度下限（%）
     * @param particleMax    粉尘颗粒度上限（≥0.5 μm 粒子数，个/m³；ISO 8 级 = 3,520,000），只有上限
     */
    record Limits(
            @DecimalMin("-100") @DecimalMax("100") BigDecimal dewPointMin,
            @DecimalMin("-100") @DecimalMax("100") BigDecimal dewPointMax,
            @DecimalMin("-100") @DecimalMax("200") BigDecimal temperatureMin,
            @DecimalMin("-100") @DecimalMax("200") BigDecimal temperatureMax,
            @DecimalMin("0") @DecimalMax("100") BigDecimal humidityMin,
            @DecimalMin("0") @DecimalMax("100") BigDecimal humidityMax,
            @DecimalMin("0") @DecimalMax("99999999999999") @Digits(integer = 14, fraction = 0) BigDecimal particleMax) {

        static Limits of(EnvZone z) {
            return new Limits(z.getDewPointMin(), z.getDewPointMax(), z.getTemperatureMin(), z.getTemperatureMax(),
                    z.getHumidityMin(), z.getHumidityMax(), z.getParticleMax());
        }
    }

    /**
     * @param siteId   所属厂区（只能选启用的厂区）
     * @param activate 为真时"保存并启用"，否则保存为草稿
     */
    record CreateEnvZone(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.envZone.codeInvalid}") String code,
            @Size(max = 200) String name,
            @NotNull Long siteId,
            @NotNull @Valid Limits limits,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 编码和所属厂区只有草稿能改。 */
    record UpdateEnvZone(
            @NotBlank @Size(max = 64) @Pattern(regexp = CODE_PATTERN, message = "{masterdata.envZone.codeInvalid}") String code,
            @Size(max = 200) String name,
            @NotNull Long siteId,
            @NotNull @Valid Limits limits,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 区域覆盖的一个工位。
     *
     * @param validTo 为空表示现在还在这个区域
     */
    record CoverageView(long id, long stationId, String stationCode, String stationName, String lineCode,
                        String lineName, OffsetDateTime validFrom, OffsetDateTime validTo, String updatedBy,
                        OffsetDateTime updatedAt) {
    }

    /** 选择用的选项（厂区、工位）。工位的 description 是所属产线和所在车间。 */
    record ChoiceView(long id, String code, String name, String description) {
    }

    /**
     * 把工位移入区域。
     *
     * @param validFrom 从什么时候开始在这个区域（不填就是现在）
     */
    record AddStations(@NotEmpty @Size(max = 500) List<Long> stationIds, OffsetDateTime validFrom) {
    }

    /**
     * 工位移出区域。
     *
     * @param validTo 到什么时候为止（不填就是现在）
     */
    record EndCoverage(OffsetDateTime validTo) {
    }
}
