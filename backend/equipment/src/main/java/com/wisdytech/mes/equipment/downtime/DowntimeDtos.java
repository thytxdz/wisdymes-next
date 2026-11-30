package com.wisdytech.mes.equipment.downtime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 设备运行状态与停机（2026-11-29）的入参和出参。
 */
public final class DowntimeDtos {

    private DowntimeDtos() {
    }

    /** 设备运行状态：前三个由设备上报，OFFLINE 是心跳超时后 MES 改的 */
    public enum RunState { RUN, IDLE, DOWN, OFFLINE }

    /**
     * 停机大类（系统固定）：FAULT 故障、CHANGEOVER 换型、MATERIAL 待料、PLANNED 计划停机、MINOR_STOP 短停、OTHER 其他。
     * 计划停机不算可用率损失；短停算性能损失，也不算可用率损失；其他都算可用率损失。
     */
    public enum Category {
        FAULT, CHANGEOVER, MATERIAL, PLANNED, MINOR_STOP, OTHER;

        /** 算不算可用率损失 */
        public boolean availabilityLoss() {
            return this != PLANNED && this != MINOR_STOP;
        }
    }

    /** AUTO 设备状态生成、MANUAL 人工补录 */
    public enum Source { AUTO, MANUAL }

    public enum ReasonStatus { ACTIVE, INACTIVE }

    // ---------- 停机原因 ----------

    @Schema(name = "DowntimeReason")
    public record ReasonView(long id, String code, Map<String, String> names, String name, Category category,
                             boolean system, int sortOrder, ReasonStatus status, int version) {
    }

    @Schema(name = "DowntimeReasonSave")
    public record ReasonSave(@NotBlank @Size(max = 64) String code, @NotEmpty Map<String, String> names,
                             @NotNull Category category, Integer sortOrder, Integer version) {
    }

    // ---------- 停机记录 ----------

    /**
     * @param pending 为真时只看还没选原因的（已结束的）
     * @param open    为真时只看还没结束的
     */
    @Schema(name = "DowntimeSearch")
    public record DowntimeSearch(Long equipmentId, Long lineId, Category category, Long reasonId, Boolean pending,
                                 Boolean open, Source source, LocalDate from, LocalDate to, String keyword,
                                 Integer page, Integer size) {
    }

    /**
     * @param durationSeconds 已结束的是总时长；没结束的是到现在为止
     */
    @Schema(name = "Downtime")
    public record DowntimeView(long id, long equipmentId, String equipmentCode, String equipmentName, Long lineId,
                               OffsetDateTime startAt, OffsetDateTime endAt, long durationSeconds,
                               LocalDate productionDate, Long shiftId, Source source, RunState deviceState,
                               String alarmCode, Long reasonId, String reasonName, Category category,
                               boolean autoClassified, String classifiedBy, OffsetDateTime classifiedAt, String remark,
                               Long repairOrderId, String repairOrderCode, int version) {
    }

    /** 批量选原因（只能选启用的原因；系统原因"短停""计划停机"也可以手工选） */
    @Schema(name = "DowntimeClassify")
    public record ClassifyRequest(@NotEmpty @Size(max = 200) List<Long> ids, @NotNull Long reasonId,
                                  @Size(max = 500) String remark) {
    }

    /** 人工补录（没接采集的设备），或修改人工补录的记录 */
    @Schema(name = "DowntimeManual")
    public record ManualRequest(@NotNull Long equipmentId, @NotNull OffsetDateTime startAt,
                                @NotNull OffsetDateTime endAt, @NotNull Long reasonId, @Size(max = 500) String remark,
                                Integer version) {
    }

    @Schema(name = "DowntimeToRepair")
    public record ToRepairRequest(@NotBlank @Size(max = 200) String title, @Size(max = 1000) String description) {
    }

    @Schema(name = "DowntimeEquipmentOption")
    public record EquipmentOption(long id, String code, String name) {
    }

    // ---------- 设备状态看板 ----------

    /**
     * @param lineCode 挂多个工位时取第一个工位的产线
     */
    @Schema(name = "EquipmentRunState")
    public record StateView(long equipmentId, String equipmentCode, String equipmentName, String lineCode,
                            String lineName, RunState state, OffsetDateTime since, String alarmCode,
                            OffsetDateTime lastSeenAt, Long openDowntimeId) {
    }

    /** 状态时间线的一段 */
    @Schema(name = "EquipmentStateSegment")
    public record StateSegment(RunState state, OffsetDateTime startAt, OffsetDateTime endAt, String alarmCode) {
    }

    // ---------- 统计 ----------

    @Schema(name = "DowntimeStatsSearch")
    public record StatsSearch(@NotNull LocalDate from, @NotNull LocalDate to, Long lineId) {
    }

    /**
     * 一台设备在日期范围里的停机统计。时间都是分钟。
     *
     * @param plannedMinutes      计划生产时间（生产日历：班次 − 休息 − 停线时段）
     * @param lossMinutes         可用率损失（故障、换型、待料、其他、还没选原因的）
     * @param minutesByCategory   各大类的停机分钟；还没选原因的放在 "PENDING"
     * @param availability        可用率 =（计划时间 − 可用率损失）÷ 计划时间，计划时间为 0 时为空
     * @param mtbfMinutes         平均故障间隔 =（计划时间 − 可用率损失）÷ 故障次数，没有故障时为空
     * @param mttrMinutes         平均修复时间 = 故障停机分钟 ÷ 故障次数，没有故障时为空
     */
    @Schema(name = "DowntimeStatsRow")
    public record StatsRow(long equipmentId, String equipmentCode, String equipmentName, long plannedMinutes,
                           long stopCount, long faultCount, long downtimeMinutes, long lossMinutes,
                           Map<String, Long> minutesByCategory, Double availability, Double mtbfMinutes,
                           Double mttrMinutes) {
    }

    // ---------- 设备上报（EIP） ----------

    /**
     * 设备上报的一条状态（也是心跳）。
     *
     * @param time 设备时间；为空用服务器接收时间
     */
    public record StateReport(String equipmentCode, RunState state, String alarmCode, OffsetDateTime time) {
    }

    /** 处理结果：errorCode 是翻译键，为空表示成功；stale 表示时间比当前状态还早，只当心跳 */
    public record StateOutcome(boolean ok, boolean stale, String errorCode) {
    }
}
