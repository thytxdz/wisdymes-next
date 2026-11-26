package com.wisdytech.mes.masterdata.route;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.masterdata.operation.Polarity;
import com.wisdytech.mes.platform.data.DataStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工艺流程接口的入参和出参。
 */
final class RouteDtos {

    /** 版本号只允许字母、数字、点、横线、下划线，例如 A01、V1.2。 */
    static final String REVISION_PATTERN = "^[A-Za-z0-9._-]+$";
    static final String LOCALE_PATTERN = "^[a-z]{2}(-[A-Z]{2})?$";
    /** 时间最多一年（分钟） */
    static final int MAX_WAIT = 525_600;
    /** 加工时长最多一年（秒） */
    static final int MAX_PROCESS = 31_536_000;

    private RouteDtos() {
    }

    /**
     * 列表里 {@code branches} 为空，只有 {@code stepCount} 和 {@code lines}（所有段的适用产线）；取单条时才带段和步骤。
     *
     * @param missing 启用前必填、但还没填的内容（名称、段的步骤和产线、合并段的产出物料……）
     * @param gaps    提示（不阻止启用）：步骤的工序在适用产线上没有启用的工位
     * @param timeLimits 跨工序时间限制（列表里为空）
     */
    record RouteView(long id, long productId, String productCode, String productName, String revision,
                     Map<String, String> names, DataStatus status, List<String> missing, int stepCount,
                     List<LineRef> lines, List<BranchView> branches, List<TimeLimitView> timeLimits,
                     List<CoverageGap> gaps, String remark,
                     Map<String, Object> ext, int version, String updatedBy, OffsetDateTime updatedAt) {
    }

    /**
     * @param next              段：流向第几段（{@code branches} 里的下标），空 = 最后一段
     * @param targetOperationId NG 分支：从哪一步的 NG 出来
     * @param returnOperationId NG 分支回到哪一步
     */
    record BranchView(long id, BranchKind kind, int sortOrder, Long outputMaterialId, String outputMaterialCode,
                      String outputMaterialName, Integer next, Long targetOperationId, NgEnd endType,
                      Long returnOperationId, List<LineRef> lines, List<StepView> steps) {
    }

    /**
     * @param judgeable 工序有参与判定的产品结果参数，可以拉出 NG 分支
     * @see StepInput 各字段的含义
     */
    @Schema(name = "RouteStepView")
    record StepView(long operationId, String operationCode, Map<String, String> operationNames,
                    Polarity operationPolarity, DataStatus operationStatus, boolean judgeable, int seq,
                    Integer safeTransferMinutes, Integer minProcessSeconds, Integer maxProcessSeconds,
                    BigDecimal cycleSeconds, String wipUnit, String semiUnit, BigDecimal semiFactor,
                    String finishedUnit, BigDecimal finishedFactor, BigDecimal yieldPercent, Integer maxRefeeds,
                    String remark) {
    }

    @Schema(name = "RouteLineRef")
    record LineRef(long id, String code, String name, DataStatus status) {
    }

    /** 这一步的工序在这条适用产线上没有启用的工位。 */
    record CoverageGap(long operationId, String operationCode, long lineId, String lineCode) {
    }

    /**
     * @param safeTransferMinutes 安全流转时间：这一步出站后，最长多久内必须投入下一道工序
     * @param minProcessSeconds   最短加工时长（进站 → 出站）
     * @param maxProcessSeconds   最长加工时长（进站 → 出站）
     * @param wipUnit             在制品主单位（计量单位编码）
     * @param semiUnit            半成品单位，和 {@code semiFactor} 一起填
     * @param semiFactor          1 个在制品主单位 = 多少个半成品单位
     * @param finishedUnit        成品单位，和 {@code finishedFactor} 一起填
     * @param finishedFactor      1 个在制品主单位 = 多少个成品单位
     * @param yieldPercent        标准合格率（%）
     * @param maxRefeeds          工序复投次数：NG 以后返工，最多可以重新投入这一步几次（NG 分支回到这一步时用它限制）
     */
    record StepInput(
            @NotNull Long operationId,
            @Min(0) @Max(MAX_WAIT) Integer safeTransferMinutes,
            @Min(0) @Max(MAX_PROCESS) Integer minProcessSeconds,
            @Min(0) @Max(MAX_PROCESS) Integer maxProcessSeconds,
            @DecimalMin("0") @Digits(integer = 9, fraction = 3) BigDecimal cycleSeconds,
            @Size(max = 16) String wipUnit,
            @Size(max = 16) String semiUnit,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal semiFactor,
            @Size(max = 16) String finishedUnit,
            @DecimalMin(value = "0", inclusive = false) @Digits(integer = 12, fraction = 6) BigDecimal finishedFactor,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal yieldPercent,
            @Min(0) @Max(99) Integer maxRefeeds,
            @Size(max = 500) String remark) {
    }

    /**
     * 跨工序时间限制：从起始工序完成（出站）到结束工序进站，最短、最长多久（分钟），至少填一个。
     * 结束工序要在起始工序后面（同一段的后面几步，或顺着"下一段"走得到的段）；相邻的两步只能填最短
     * （最长用起始工序的安全流转时间），
     * 两道工序都不能是 NG 分支里的步骤。
     */
    record TimeLimitView(long fromOperationId, String fromOperationCode, long toOperationId, String toOperationCode,
                         Integer minMinutes, Integer maxMinutes, String remark) {
    }

    record TimeLimitInput(
            @NotNull Long fromOperationId,
            @NotNull Long toOperationId,
            @Min(0) @Max(MAX_WAIT) Integer minMinutes,
            @Min(0) @Max(MAX_WAIT) Integer maxMinutes,
            @Size(max = 500) String remark) {
    }

    /**
     * 一段或一条 NG 分支。只对某种有意义的字段，另一种填了也不保存。
     *
     * @param outputMaterialId  段的产出物料（和别的段合并时启用前必填）
     * @param next              段：流向第几段（这个列表里的下标，从 0 开始），空 = 最后一段
     * @param targetOperationId NG 分支：来源步骤
     * @param endType           NG 分支走完以后：回到某一步复测，或待处置
     * @param returnOperationId NG 分支回到哪一步
     * @param lineIds           段的适用产线，多选 = 任意一条都能生产
     */
    record BranchInput(
            @NotNull BranchKind kind,
            Long outputMaterialId,
            @Min(0) Integer next,
            Long targetOperationId,
            NgEnd endType,
            Long returnOperationId,
            @Size(max = 100) List<@NotNull Long> lineIds,
            @NotNull @Size(max = 300) List<@Valid @NotNull StepInput> steps) {
    }

    /**
     * 段、NG 分支和步骤随流程整体保存。名称、步骤、产线等是"启用前必填"，草稿可以先空着；
     * 但结构必须对（至少一段、工序不重复、下一段不成环、NG 来源和返回点存在、时间限制的前后顺序对……）。
     *
     * @param timeLimits 跨工序时间限制，不填等于没有
     *
     * @param activate 为真时"保存并启用"
     */
    record CreateRoute(
            @NotNull Long productId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.route.revisionInvalid}") String revision,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            @NotNull @Size(min = 1, max = 50) List<@Valid @NotNull BranchInput> branches,
            @Size(max = 50) List<@Valid @NotNull TimeLimitInput> timeLimits,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            Boolean activate) {
    }

    /** 只有草稿能改。 */
    record UpdateRoute(
            @NotNull Long productId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.route.revisionInvalid}") String revision,
            @NotNull Map<@Pattern(regexp = LOCALE_PATTERN) String, @Size(max = 100) String> names,
            @NotNull @Size(min = 1, max = 50) List<@Valid @NotNull BranchInput> branches,
            @Size(max = 50) List<@Valid @NotNull TimeLimitInput> timeLimits,
            @Size(max = 500) String remark,
            Map<String, Object> ext,
            @NotNull Integer version) {
    }

    /**
     * 复制为新版本（草稿）。
     *
     * @param productId 复制给哪个产品，不填 = 同一个产品（例如新产品 B 照着产品 A 的流程改）
     */
    record CopyRoute(
            Long productId,
            @NotBlank @Size(max = 20) @Pattern(regexp = REVISION_PATTERN, message = "{masterdata.route.revisionInvalid}") String revision) {
    }

    /**
     * 编辑页面要选的东西（有流程的新建或修改权限就能取，不要求物料、工序、工厂结构的查看权限）。
     * 草稿和停用的也返回，由前端标出状态；启用时才要求都是启用的。
     */
    @Schema(name = "RouteFormOptions")
    record FormOptions(List<ProductOption> products, List<OperationChoice> operations, List<LineRef> lines,
                       List<UnitOption> units) {
    }

    /** 计量单位（步骤的在制品、半成品、成品单位） */
    @Schema(name = "RouteUnitOption")
    record UnitOption(String code, Map<String, String> names, DataStatus status) {
    }

    record ProductOption(long id, String code, String name, String spec, DataStatus status) {
    }

    /**
     * @param judgeable 有参与判定的产品结果参数，可以拉出 NG 分支
     * @param lineIds   有这道工序的启用工位的产线（编辑页按段的产线筛选工序）
     */
    record OperationChoice(long id, String code, Map<String, String> names, Polarity polarity, String areaName,
                           DataStatus status, boolean judgeable, List<Long> lineIds) {
    }
}
