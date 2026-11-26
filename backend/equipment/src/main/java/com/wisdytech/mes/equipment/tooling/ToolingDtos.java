package com.wisdytech.mes.equipment.tooling;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 工装台账与装机（2026-11-26）的入参和出参。
 */
public final class ToolingDtos {

    private ToolingDtos() {
    }

    public enum ToolingState { IDLE, IN_USE, REPAIR, SCRAPPED }

    /** 拆下后的去向：闲置、待修（自动建维修工单）、报废 */
    public enum RemovedTo { IDLE, REPAIR, SCRAPPED }

    // ---------- 工装位置（设备型号上的模板） ----------

    @Schema(name = "ToolingModelOption")
    public record ModelOption(long id, String code, String name) {
    }

    @Schema(name = "ToolingPositionView")
    public record PositionView(long id, long modelId, String code, String name, int sortOrder, String remark,
                               int version) {
    }

    /**
     * @param id      已有的行；新行为空
     * @param version 打开页面时的版本号；新行为空
     */
    @Schema(name = "ToolingPositionRow")
    public record PositionRow(Long id, @NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]+$",
            message = "{equipment.position.codePattern}") String code, @NotBlank @Size(max = 200) String name,
                              @Min(0) Integer sortOrder, @Size(max = 500) String remark, Integer version) {
    }

    /**
     * 一次保存一个型号的全部位置：没有出现在 rows 里的已有位置会被删除（装过工装的不能删）。
     */
    @Schema(name = "ToolingSavePositions")
    public record SavePositions(@NotNull Long modelId, @NotNull @Valid List<PositionRow> rows) {
    }

    // ---------- 工装台账 ----------

    /**
     * @param keyword 工装编码、名称、序列号
     */
    @Schema(name = "ToolingToolingSearch")
    public record ToolingSearch(String keyword, ToolingState state, Long materialId, Long equipmentId, Integer page,
                                Integer size) {
    }

    /**
     * @param materialId 工装型号（物料类型"工装备件"的物料）
     * @param name       为空时用物料名称
     */
    public record SaveTooling(@NotBlank @Size(max = 64) @Pattern(regexp = "^[A-Za-z0-9._-]+$",
            message = "{equipment.tooling.codePattern}") String code, @NotNull Long materialId,
                              @Size(max = 200) String name, @Size(max = 64) String serialNo,
                              @Size(max = 64) String responsible, LocalDate receivedDate,
                              @Size(max = 500) String remark, Integer version) {
    }

    /** 当前装在哪里 */
    @Schema(name = "ToolingMounted")
    public record Mounted(long installationId, long equipmentId, String equipmentCode, long positionId,
                          String positionCode, String positionName, OffsetDateTime installedAt) {
    }

    public record ToolingView(long id, String code, long materialId, String materialCode, String materialName,
                              String name, String serialNo, ToolingState state, String responsible,
                              LocalDate receivedDate, String remark, Mounted mounted, int version, String createdBy,
                              OffsetDateTime createdAt, String updatedBy, OffsetDateTime updatedAt) {
    }

    @Schema(name = "ToolingTypeOption")
    public record TypeOption(long id, String code, String name, String spec) {
    }

    @Schema(name = "ToolingEquipmentOption")
    public record EquipmentOption(long id, String code, String name, Long modelId, String modelCode) {
    }

    // ---------- 装机 ----------

    @Schema(name = "ToolingInstallationView")
    public record InstallationView(long id, long toolingId, String toolingCode, String toolingName, long equipmentId,
                                   String equipmentCode, long positionId, String positionCode, String positionName,
                                   String installedBy, OffsetDateTime installedAt, String removedBy,
                                   OffsetDateTime removedAt, RemovedTo removedTo, String removeReason) {
    }

    /** 设备的一个工装位置和上面装着的工装（没装为空） */
    @Schema(name = "ToolingSlotView")
    public record SlotView(long positionId, String positionCode, String positionName, Long toolingId,
                           String toolingCode, String toolingName, Long installationId, OffsetDateTime installedAt) {
    }

    @Schema(name = "ToolingVersion")
    public record VersionRequest(@NotNull Integer version) {
    }

    @Schema(name = "ToolingInstallRequest")
    public record InstallRequest(@NotNull Long equipmentId, @NotNull Long positionId, @NotNull Integer version) {
    }

    @Schema(name = "ToolingRemoveRequest")
    public record RemoveRequest(@NotNull RemovedTo to, @Size(max = 500) String reason, @NotNull Integer version) {
    }

    /**
     * 更换：把设备这个位置上的工装拆下（去向 to），装上新工装。
     */
    @Schema(name = "ToolingReplaceRequest")
    public record ReplaceRequest(@NotNull Long equipmentId, @NotNull Long positionId, @NotNull Long newToolingId,
                                 @NotNull RemovedTo to, @Size(max = 500) String reason) {
    }

    @Schema(name = "ToolingScrap")
    public record ScrapRequest(@Size(max = 500) String reason, @NotNull Integer version) {
    }
}
