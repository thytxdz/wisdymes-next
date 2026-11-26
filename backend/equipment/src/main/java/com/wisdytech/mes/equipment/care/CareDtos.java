package com.wisdytech.mes.equipment.care;

import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.platform.data.DataStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 点检、保养、校验（2026-11-26，同一套"计划 → 任务 → 记录"模型）的入参和出参。
 */
public final class CareDtos {

    private CareDtos() {
    }

    /** INSPECTION 点检、MAINTENANCE 保养、CALIBRATION 校验 */
    public enum CareKind { INSPECTION, MAINTENANCE, CALIBRATION }

    /** SHIFT 每个班次（只有点检）、CALENDAR 按日历周期 */
    public enum TriggerType { SHIFT, CALENDAR }

    /** CHECK 合格 / 不合格、NUMBER 填实测值按上下限判定 */
    public enum ValueType { CHECK, NUMBER }

    public enum TaskStatus { OPEN, PENDING_CONFIRM, DONE, CANCELLED }

    public enum Judgement { PASS, FAIL }

    // ---------- 计划 ----------

    /**
     * @param keyword 计划编码、名称
     */
    @Schema(name = "CarePlanSearch")
    public record PlanSearch(CareKind kind, DataStatus status, AssetType targetType, Long targetClassId,
                             String keyword, Integer page, Integer size) {
    }

    @Schema(name = "CarePlanItemInput")
    public record PlanItemInput(@NotBlank @Size(max = 200) String name, @Size(max = 200) String method,
                                @Size(max = 500) String standard, @NotNull ValueType valueType,
                                @Size(max = 32) String unit, BigDecimal lowerLimit, BigDecimal upperLimit) {
    }

    /**
     * 单台设备 / 工装的例外。
     *
     * @param cycleDays 不为空时代替计划的周期
     * @param excluded  为真时这台不做
     */
    @Schema(name = "CarePlanOverrideInput")
    public record OverrideInput(@NotNull Long assetId, @Min(1) @Max(3660) Integer cycleDays, Boolean excluded) {
    }

    /**
     * 新建、修改计划。名称、对象类别、周期（按日历时）、级别（保养时）、项目可以先不填，启用前必须填。
     *
     * @param targetClassId 设备型号（对象是设备时）或工装型号物料（对象是工装时）
     * @param level         保养级别（业务字典 equipment.maintenanceLevel），只有保养用
     * @param startDate     第一次到期日，不填就是启用当天
     * @param activate      新建时 true 表示保存并启用
     */
    @Schema(name = "CareSavePlan")
    public record SavePlan(@NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]+$",
            message = "{equipment.plan.codePattern}") String code, @Size(max = 200) String name,
                           @NotNull CareKind kind, @NotNull AssetType targetType, Long targetClassId,
                           @Size(max = 64) String level, @NotNull TriggerType triggerType,
                           @Min(1) @Max(3660) Integer cycleDays, LocalDate startDate, Boolean requireConfirm,
                           Boolean stopRequired, @Size(max = 500) String remark,
                           @Valid List<PlanItemInput> items, @Valid List<OverrideInput> overrides, Boolean activate,
                           Integer version) {
    }

    /**
     * @param missingFields 启用前还没填的字段，前端显示"待补充"
     */
    public record CarePlanView(long id, String code, String name, CareKind kind, AssetType targetType,
                               Long targetClassId, String targetClassCode, String targetClassName, String level,
                               String levelLabel, TriggerType triggerType, Integer cycleDays, LocalDate startDate,
                               boolean requireConfirm, boolean stopRequired, DataStatus status, String remark,
                               int itemCount, List<String> missingFields, int version, String createdBy,
                               OffsetDateTime createdAt, String updatedBy, OffsetDateTime updatedAt) {
    }

    @Schema(name = "CarePlanItemView")
    public record PlanItemView(long id, int lineNo, String name, String method, String standard, ValueType valueType,
                               String unit, BigDecimal lowerLimit, BigDecimal upperLimit) {
    }

    @Schema(name = "CarePlanOverrideView")
    public record OverrideView(long id, long assetId, String assetCode, Integer cycleDays, boolean excluded) {
    }

    /**
     * @param schedules 按日历的计划：每台设备的上次完成和下次到期
     */
    @Schema(name = "CarePlanDetail")
    public record PlanDetail(CarePlanView plan, List<PlanItemView> items, List<OverrideView> overrides,
                             List<ScheduleView> schedules) {
    }

    @Schema(name = "CareScheduleView")
    public record ScheduleView(long assetId, String assetCode, OffsetDateTime lastDoneAt, LocalDate nextDue) {
    }

    /** 对象类别：设备型号或工装型号 */
    @Schema(name = "CareTargetClassOption")
    public record TargetClassOption(long id, String code, String name) {
    }

    @Schema(name = "CareAssetOption")
    public record AssetOption(long id, String code, String name) {
    }

    // ---------- 任务 ----------

    /**
     * @param keyword 任务号、资产编码
     * @param overdue 为真时只看超期的（待执行且到期日已过）
     */
    @Schema(name = "CareTaskSearch")
    public record TaskSearch(CareKind kind, TaskStatus status, AssetType assetType, String keyword, Boolean overdue,
                             LocalDate dueFrom, LocalDate dueTo, Integer page, Integer size) {
    }

    /**
     * @param planNames 合并进来的计划名称（用"、"连接）
     * @param overdue   待执行且到期日已过
     */
    public record CareTaskView(long id, String code, CareKind kind, AssetType assetType, long assetId,
                               String assetCode, String assetName, LocalDate dueDate, LocalDate productionDate,
                               String shiftCode, TaskStatus status, boolean overdue, Judgement result,
                               String planNames, String remark, String executedBy, OffsetDateTime executedAt,
                               String confirmedBy, OffsetDateTime confirmedAt, String confirmRemark,
                               String cancelReason, Long repairOrderId, String repairOrderCode, int version,
                               OffsetDateTime createdAt) {
    }

    @Schema(name = "CareTaskPlanView")
    public record TaskPlanView(long planId, String planCode, String planName, String level, String levelLabel,
                               LocalDate dueDate, boolean requireConfirm) {
    }

    @Schema(name = "CareTaskLineView")
    public record TaskLineView(long id, long planId, int lineNo, String name, String method, String standard,
                               ValueType valueType, String unit, BigDecimal lowerLimit, BigDecimal upperLimit,
                               BigDecimal valueNumber, Boolean valueCheck, Judgement judgement, String remark) {
    }

    @Schema(name = "CareTaskDetail")
    public record TaskDetail(CareTaskView task, List<TaskPlanView> plans, List<TaskLineView> lines) {
    }

    @Schema(name = "CareExecuteLine")
    public record ExecuteLine(@NotNull Long lineId, BigDecimal valueNumber, Boolean valueCheck,
                              @Size(max = 500) String remark) {
    }

    /**
     * 执行：每个项目都要填（合格 / 不合格，或实测值）。
     *
     * @param reportRepair 有不合格项时同时报修
     * @param repairTitle  报修标题，不填就用"任务号 + 不合格项"
     */
    @Schema(name = "CareExecuteRequest")
    public record ExecuteRequest(@NotNull Integer version, @NotEmpty @Valid List<ExecuteLine> lines,
                                 @Size(max = 500) String remark, Boolean reportRepair,
                                 @Size(max = 200) String repairTitle) {
    }

    /**
     * @param approved 通过就完成；不通过退回重做，必须写原因
     */
    @Schema(name = "CareConfirmRequest")
    public record ConfirmRequest(@NotNull Integer version, @NotNull Boolean approved, @Size(max = 500) String note) {
    }

    /** 取消（跳过本次）：按日历的计划从这次的到期日顺延一个周期 */
    @Schema(name = "CareCancelRequest")
    public record CancelRequest(@NotNull Integer version, @NotBlank @Size(max = 500) String reason) {
    }

    /** 已执行且不合格、还没报修的任务转报修 */
    @Schema(name = "CareRepairRequest")
    public record RepairRequest(@NotNull Integer version, @Size(max = 200) String title) {
    }

    /**
     * @param created 新建的任务数
     * @param merged  合并进已有任务的计划数
     */
    @Schema(name = "CareGenerateResult")
    public record GenerateResult(int created, int merged) {
    }
}
