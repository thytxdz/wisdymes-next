package com.wisdytech.mes.masterdata.process;

import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工艺标准和配方接口的入参和出参（2026-11-21 决策）。
 */
final class ProcessDtos {

    /** 版本号只允许字母、数字、点、横线、下划线，例如 A01、V1.2。 */
    static final String REVISION_PATTERN = "^[A-Za-z0-9._-]+$";

    private ProcessDtos() {
    }

    // ---------- 编辑页的选项（两边共用） ----------

    /**
     * 编辑页要选的东西。草稿和停用的也返回，由前端标出状态；启用时才要求都是启用的。
     *
     * @param materials 产品和物料（PRODUCT 产品、PURCHASED 物料）
     * @param params    工序参数（工艺标准只用产品特性，配方只用过程特性和设备设定）
     * @param models    设备型号
     */
    record ProcessFormOptions(List<ProcessMaterial> materials, List<ProcessOperation> operations,
                              List<ProcessParam> params, List<ProcessModel> models) {
    }

    record ProcessMaterial(long id, String code, String name, String spec, String type, DataStatus status) {
    }

    record ProcessOperation(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /**
     * @param paramType   PRODUCT 产品特性、PROCESS 过程特性、SETTING 设备设定
     * @param dataType    NUMBER 数值、TEXT 文本、BOOLEAN 是否
     * @param judge       参与 OK/NG 判定（只有按产品采集的产品特性）
     * @param collectMode PER_UNIT 按产品、SAMPLED 连续测 / 按时间采样（设备设定没有）
     * @param settingCode 过程特性对应的设定参数编码
     * @param special     特殊特性
     */
    record ProcessParam(long id, long operationId, String paramType, String code, Map<String, String> names,
                        String dataType, String unit, Integer decimals, boolean judge, String collectMode,
                        String settingCode, boolean special) {
    }

    /** @param supplierName 设备厂家；@param operationIds 型号能做的工序 */
    record ProcessModel(long id, String code, String name, String supplierName, List<Long> operationIds,
                        DataStatus status) {
    }

    /**
     * 复制为新版本（草稿），生效日期是今天。
     *
     * @param materialId 复制给哪个产品，不填 = 同一个产品
     */
    record CopyVersion(
            Long materialId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.process.revisionInvalid}") String revision) {
    }

    // ---------- 工艺标准 ----------

    /**
     * 列表里 {@code items} 为空，只有 {@code itemCount}；取单条时才带行。
     *
     * @param current 生产时用的版本：同一产品里，已启用、生效日期不晚于今天的版本中最新的那个
     * @param missing  启用前必填、但还没填的内容
     * @param specials 这个产品标为特殊特性的参数（产品特性、过程特性）；列表里为空
     */
    record StandardView(long id, long materialId, String materialCode, String materialName, String materialSpec,
                        String revision, LocalDate effectiveDate, DataStatus status, boolean current,
                        List<String> missing, int itemCount, int operationCount, List<StandardItemView> items,
                        List<Long> specials, String remark, Map<String, Object> ext, int version, String updatedBy,
                        OffsetDateTime updatedAt) {
    }

    /** 一个参数的标准。字段含义见 {@link StandardItemInput}。 */
    record StandardItemView(long paramId, long operationId, BigDecimal lowerLimit, BigDecimal target,
                            BigDecimal upperLimit, String targetText, String remark) {
    }

    /**
     * 一个参数的标准：数值参数填下限 / 标准值 / 上限（下限 ≤ 标准值 ≤ 上限），是否、文本参数填期望值。
     * 什么都没填的行不保存。
     *
     * @param targetText 是否、文本参数的期望值（是否参数用 true / false）
     */
    record StandardItemInput(
            @NotNull Long paramId,
            @Digits(integer = 12, fraction = 6) BigDecimal lowerLimit,
            @Digits(integer = 12, fraction = 6) BigDecimal target,
            @Digits(integer = 12, fraction = 6) BigDecimal upperLimit,
            @Size(max = 200) String targetText,
            @Size(max = 500) String remark) {
    }

    /**
     * @param specials 标为特殊特性的参数（产品特性、过程特性），不填 = 没有；新建时页面按工序的"默认特殊特性"带出来
     * @param activate 为真时"保存并启用"
     */
    record CreateStandard(
            @NotNull Long materialId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.process.revisionInvalid}") String revision,
            LocalDate effectiveDate,
            @NotNull @Size(max = 2000) List<@Valid @NotNull StandardItemInput> items,
            @Size(max = 2000) List<@NotNull Long> specials,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 只有草稿能改；产品不能改。 */
    record UpdateStandard(
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.process.revisionInvalid}") String revision,
            LocalDate effectiveDate,
            @NotNull @Size(max = 2000) List<@Valid @NotNull StandardItemInput> items,
            @Size(max = 2000) List<@NotNull Long> specials,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    // ---------- 配方 ----------

    /**
     * 列表里内容都为空，只有 {@code contentCount}（参数 + 物料 + 工步的行数）；取单条时才带内容。
     *
     * @param recipeType PARAMETER 参数配方、MIXING 匀浆制胶配方、FORMATION 化成分容工步配方
     * @param current    生产时用的版本：同一产品 + 工序 + 设备型号里，已启用、生效日期不晚于今天的版本中最新的那个
     * @param solventRatio 匀浆制胶：按目标固含量算出来的溶剂加入量 %（没有溶剂行或算不出来时为空）
     * @param specialParamIds 特殊特性：按产品当前使用的工艺标准；产品还没有时用工序的默认特殊特性（列表里为空）
     */
    record RecipeView(long id, RecipeType recipeType, long materialId, String materialCode, String materialName,
                      long operationId, String operationCode, Map<String, String> operationNames,
                      Long equipmentModelId, String equipmentModelCode, String equipmentModelName, String revision,
                      LocalDate effectiveDate, String equipmentRecipeCode, BigDecimal targetSolidContent,
                      DataStatus status, boolean current, List<String> missing, int contentCount,
                      List<RecipeParamView> params, List<RecipeMaterialView> materials,
                      List<MixingStepView> mixingSteps, List<FormationStepView> formationSteps,
                      BigDecimal solventRatio, List<Long> specialParamIds, String remark,
                      Map<String, Object> ext, int version,
                      String updatedBy, OffsetDateTime updatedAt) {
    }

    record RecipeParamView(long paramId, BigDecimal target, BigDecimal lowerLimit, BigDecimal upperLimit,
                           String targetText, String remark) {
    }

    /**
     * @param wetRatio 加入量 %（湿基）= 干料配比 × 目标固含量 ÷ 物料固含量；溶剂是 100 减去其他物料
     */
    record RecipeMaterialView(int lineNo, long materialId, String materialCode, String materialName,
                              DataStatus materialStatus, MaterialKind kind, BigDecimal dryRatio,
                              BigDecimal solidContent, BigDecimal wetRatio, String remark) {
    }

    record MixingStepView(int stepNo, MixingAction action, Long materialId, String materialCode,
                          BigDecimal feedPercent, BigDecimal feedTolerance, BigDecimal durationMin,
                          BigDecimal durationTol, BigDecimal revolutionRpm, BigDecimal revolutionTol,
                          BigDecimal dispersionRpm, BigDecimal dispersionTol, BigDecimal temperatureC,
                          BigDecimal temperatureTol, BigDecimal vacuumKpa, BigDecimal vacuumTol, String remark) {
    }

    record FormationStepView(int stepNo, FormationStepType stepType, BigDecimal currentA, BigDecimal voltageV,
                             BigDecimal durationMin, BigDecimal cutoffVoltageV, BigDecimal cutoffCurrentA,
                             BigDecimal cutoffCapacityAh, BigDecimal temperatureC, boolean capacityStep,
                             String remark) {
    }

    /**
     * 配方的一个参数。设备设定：设定值 + 允许范围；过程特性：允许范围。什么都没填的行不保存。
     * 下发还是校验不在配方里定：设备调下发接口就下发设定值，上报设定值就按范围校验（2026-11-22）。
     */
    record RecipeParamInput(
            @NotNull Long paramId,
            @Digits(integer = 12, fraction = 6) BigDecimal target,
            @Digits(integer = 12, fraction = 6) BigDecimal lowerLimit,
            @Digits(integer = 12, fraction = 6) BigDecimal upperLimit,
            @Size(max = 200) String targetText,
            @Size(max = 500) String remark) {
    }

    /**
     * 匀浆制胶的物料配比。
     *
     * @param dryRatio     干料配比 %（溶剂不填）；所有非溶剂物料合计 100
     * @param solidContent 物料自己的固含量 %（胶液、导电浆这类带溶剂的物料填，不填按 100；溶剂不填）
     */
    record RecipeMaterialInput(
            @NotNull Long materialId,
            @NotNull MaterialKind kind,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal dryRatio,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal solidContent,
            @Size(max = 500) String remark) {
    }

    /**
     * 匀浆制胶的一个工步。
     *
     * @param materialId  投料的物料（投料、投料并搅拌时必填，必须是配比里的物料）
     * @param feedPercent 这一步投入该物料总量的百分之多少（同一物料各步合计 100）
     * @param feedTolerance 加料精度 ±%
     */
    record MixingStepInput(
            @NotNull MixingAction action,
            Long materialId,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 3, fraction = 3) BigDecimal feedPercent,
            @DecimalMin("0") @Digits(integer = 3, fraction = 3) BigDecimal feedTolerance,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 7, fraction = 2) BigDecimal durationMin,
            @DecimalMin("0") @Digits(integer = 7, fraction = 2) BigDecimal durationTol,
            @DecimalMin("0") @Digits(integer = 7, fraction = 2) BigDecimal revolutionRpm,
            @DecimalMin("0") @Digits(integer = 7, fraction = 2) BigDecimal revolutionTol,
            @DecimalMin("0") @Digits(integer = 7, fraction = 2) BigDecimal dispersionRpm,
            @DecimalMin("0") @Digits(integer = 7, fraction = 2) BigDecimal dispersionTol,
            @Digits(integer = 5, fraction = 2) BigDecimal temperatureC,
            @DecimalMin("0") @Digits(integer = 5, fraction = 2) BigDecimal temperatureTol,
            @Digits(integer = 5, fraction = 2) BigDecimal vacuumKpa,
            @DecimalMin("0") @Digits(integer = 5, fraction = 2) BigDecimal vacuumTol,
            @Size(max = 500) String remark) {
    }

    /**
     * 化成分容的一个工步。各类型要填的：静置填时间；恒流充放电填电流和截止条件（截止电压、时间、容量至少一个）；
     * 恒压充电填电压和截止条件（截止电流、时间、容量至少一个）；恒流恒压充电填电流、电压和截止条件。
     * 用不到的字段保存时清掉。
     *
     * @param durationMin  静置的时长；充放电工步的截止时间（分钟）
     * @param capacityStep 分容取容量的工步（只能有一个，必须是恒流放电）
     */
    record FormationStepInput(
            @NotNull FormationStepType stepType,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 4) BigDecimal currentA,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 4) BigDecimal voltageV,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal durationMin,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 4) BigDecimal cutoffVoltageV,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 4) BigDecimal cutoffCurrentA,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 4) BigDecimal cutoffCapacityAh,
            @Digits(integer = 5, fraction = 2) BigDecimal temperatureC,
            Boolean capacityStep,
            @Size(max = 500) String remark) {
    }

    /**
     * 新建配方。类型、产品、工序建好后不能改；设备型号草稿时可以改（为空 = 这道工序的所有型号通用）。
     *
     * @param equipmentRecipeCode 设备上的配方号 / 程序号
     * @param targetSolidContent  匀浆制胶：目标固含量 %
     * @param activate            为真时"保存并启用"
     */
    record CreateRecipe(
            @NotNull RecipeType recipeType,
            @NotNull Long materialId,
            @NotNull Long operationId,
            Long equipmentModelId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.process.revisionInvalid}") String revision,
            LocalDate effectiveDate,
            @Size(max = 64) String equipmentRecipeCode,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal targetSolidContent,
            @Size(max = 500) List<@Valid @NotNull RecipeParamInput> params,
            @Size(max = 100) List<@Valid @NotNull RecipeMaterialInput> materials,
            @Size(max = 200) List<@Valid @NotNull MixingStepInput> mixingSteps,
            @Size(max = 500) List<@Valid @NotNull FormationStepInput> formationSteps,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 只有草稿能改。 */
    record UpdateRecipe(
            Long equipmentModelId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.process.revisionInvalid}") String revision,
            LocalDate effectiveDate,
            @Size(max = 64) String equipmentRecipeCode,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal targetSolidContent,
            @Size(max = 500) List<@Valid @NotNull RecipeParamInput> params,
            @Size(max = 100) List<@Valid @NotNull RecipeMaterialInput> materials,
            @Size(max = 200) List<@Valid @NotNull MixingStepInput> mixingSteps,
            @Size(max = 500) List<@Valid @NotNull FormationStepInput> formationSteps,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }
}
