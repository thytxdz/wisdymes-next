package com.wisdytech.mes.equipment.repair;

import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 维修工单（2026-11-26）的入参和出参。设备和工装共用一种工单。
 */
public final class RepairDtos {

    private RepairDtos() {
    }

    public enum RepairStatus { REPORTED, IN_REPAIR, OUTSOURCED, PENDING_CONFIRM, CLOSED, CANCELLED }

    public enum Urgency { LOW, NORMAL, HIGH }

    /** MANUAL 手工报修、CARE_TASK 点检 / 保养 / 校验不合格转来、TOOLING_REMOVAL 工装拆下待修、DOWNTIME 停机记录转来 */
    public enum RepairSource { MANUAL, CARE_TASK, TOOLING_REMOVAL, DOWNTIME }

    public enum RepairAction { REPORT, ACCEPT, OUTSOURCE, RETURN, FINISH, CONFIRM, REJECT, CANCEL }

    /**
     * @param keyword 工单号、资产编码、标题
     * @param open    为真时只看没结束的（不是已关闭、已取消）
     */
    @Schema(name = "RepairSearch")
    public record RepairSearch(RepairStatus status, AssetType assetType, Long assetId, String keyword, Boolean open,
                               LocalDate from, LocalDate to, Integer page, Integer size) {
    }

    @Schema(name = "RepairAssetOption")
    public record AssetOption(AssetType type, long id, String code, String name) {
    }

    public record ReportRequest(@NotNull AssetType assetType, @NotNull Long assetId,
                                @NotBlank @Size(max = 200) String title, @Size(max = 1000) String description,
                                Boolean stopped, Urgency urgency) {
    }

    @Schema(name = "RepairVersion")
    public record VersionRequest(@NotNull Integer version) {
    }

    public record OutsourceRequest(@NotNull Integer version, @NotBlank @Size(max = 200) String vendor,
                                   LocalDate expectedReturn, @Size(max = 1000) String note) {
    }

    @Schema(name = "RepairReturn")
    public record ReturnRequest(@NotNull Integer version, @Size(max = 1000) String note) {
    }

    /**
     * @param causeCode 故障原因分类（业务字典 equipment.faultCause）
     */
    public record FinishRequest(@NotNull Integer version, @NotBlank @Size(max = 64) String causeCode,
                                @Size(max = 1000) String cause, @NotBlank @Size(max = 1000) String solution) {
    }

    /**
     * @param approved 通过就关闭；不通过回到维修中，必须写原因
     */
    @Schema(name = "RepairConfirm")
    public record ConfirmRequest(@NotNull Integer version, @NotNull Boolean approved, @Size(max = 1000) String note) {
    }

    @Schema(name = "RepairCancel")
    public record CancelRequest(@NotNull Integer version, @NotBlank @Size(max = 500) String reason) {
    }

    /**
     * @param responseMinutes 报修到接单（分钟）
     * @param repairMinutes   开始维修到维修完成（分钟），委外期间也算
     */
    public record RepairView(long id, String code, AssetType assetType, long assetId, String assetCode, String assetName,
                             String title, String description, boolean stopped, Urgency urgency, RepairSource source,
                             Long sourceTaskId, RepairStatus status, String reportedBy, OffsetDateTime reportedAt,
                             String acceptedBy, OffsetDateTime acceptedAt, OffsetDateTime repairStartedAt,
                             OffsetDateTime repairFinishedAt, String causeCode, String causeLabel, String cause,
                             String solution, String vendor, OffsetDateTime outsourcedAt, LocalDate expectedReturn,
                             OffsetDateTime returnedAt, String confirmedBy, OffsetDateTime confirmedAt,
                             String cancelReason, Long responseMinutes, Long repairMinutes, int version) {
    }

    public record RepairLogView(long id, RepairAction action, RepairStatus fromStatus, RepairStatus toStatus,
                                String note, String actor, OffsetDateTime occurredAt) {
    }

    public record RepairDetail(RepairView order, List<RepairLogView> logs) {
    }
}
