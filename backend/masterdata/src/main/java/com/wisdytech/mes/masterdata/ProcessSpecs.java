package com.wisdytech.mes.masterdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工序参数、工艺标准、配方、环境区的公开查询接口（2026-11-29，追溯用）：追溯明细按工序参数的分类把设备上报的值分成
 * 产品特性 / 过程特性，上下限取工艺标准，设定值取配方（"法"），环境区取工位所在的区（"环"）。
 */
public interface ProcessSpecs {

    /** 工序的全部参数（产品特性、过程特性、设备设定），按类型和排序 */
    List<ParamSpec> operationParams(long operationId);

    /** 物料（工单生产的物料）现在生效的工艺标准：启用的、生效日期不晚于今天的里最新的；没有时为空 */
    Optional<StandardSpec> activeStandard(long materialId);

    /** 物料在这道工序现在生效的配方（参数配方、搅拌配方……，可能有多个设备型号的） */
    List<RecipeSpec> activeRecipes(long materialId, long operationId);

    /** 某个时刻工位所在的环境区；工位不在任何环境区时为空 */
    Optional<EnvZoneSpec> envZoneOfStation(long stationId, OffsetDateTime at);

    /**
     * 工序参数。
     *
     * @param type        PRODUCT 产品特性、PROCESS 过程特性、SETTING 设备设定
     * @param collectMode PER_UNIT 按产品（每卷 / 每颗一个值）、SAMPLED 按时间采样（曲线）；设备设定为空
     * @param special     特殊特性（客户特殊特性清单里的 ☆）
     */
    record ParamSpec(long id, String code, Map<String, String> names, String type, String collectMode,
                     String dataType, String unit, boolean special, boolean judge) {
    }

    /** 工艺标准（产品特性的上下限），limits 按参数 ID */
    record StandardSpec(long id, String revision, LocalDate effectiveDate, Map<Long, Limit> limits) {
    }

    record Limit(BigDecimal lower, BigDecimal target, BigDecimal upper, String targetText) {
    }

    /**
     * 配方。
     *
     * @param recipeType         PARAMETER 参数配方、MIXING 搅拌配方、FORMATION 化成配方
     * @param equipmentModelCode 适用的设备型号（为空表示不限）
     */
    record RecipeSpec(long id, String recipeType, String revision, LocalDate effectiveDate,
                      String equipmentRecipeCode, String equipmentModelCode, List<RecipeSetting> settings) {
    }

    record RecipeSetting(String code, Map<String, String> names, String unit, BigDecimal lower, BigDecimal target,
                         BigDecimal upper, String targetText) {
    }

    /** 环境区和它的控制范围（温度 ℃、湿度 %RH、露点 ℃、粉尘颗粒 个/m³） */
    record EnvZoneSpec(long id, String code, String name, BigDecimal temperatureMin, BigDecimal temperatureMax,
                       BigDecimal humidityMin, BigDecimal humidityMax, BigDecimal dewPointMin,
                       BigDecimal dewPointMax, BigDecimal particleMax) {
    }
}
