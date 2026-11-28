package com.wisdytech.mes.quality.hold;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 冻结单（2026-11-26，质量第 1 批）的入参和出参。
 */
public final class HoldDtos {

    private HoldDtos() {
    }

    public enum HoldStatus { OPEN, CLOSED }

    public enum TargetType { UNIT, BATCH, MATERIAL_LOT }

    public enum ItemStatus { HELD, RELEASED, DISPOSED }

    /**
     * @param keyword 冻结单号，或冻结对象的条码 / 批次号
     */
    @Schema(name = "HoldSearch")
    public record HoldSearch(HoldStatus status, String keyword, Integer page, Integer size) {
    }

    /**
     * 新建冻结单（保存即生效）。至少要有一个对象：条码、"设备 + 时间段"、生产批次、物料批次可以一起用。
     *
     * @param blockOperationId 到这道工序前才拦截；为空表示立即拦截
     * @param unitCodes        在制品条码（扫码或从 Excel 粘贴）
     * @param window           按"设备 + 时间段"圈定：这段时间在这台设备上进过站的在制品
     * @param batchIds         生产批次（冻结期间这个批次新产生的在制品也拦截）
     * @param lotIds           物料批次（改成冻结状态，投料校验永远拦截）
     */
    @Schema(name = "HoldCreateRequest")
    public record CreateHold(@NotBlank @Size(max = 64) String reasonCode, @Size(max = 1000) String description,
                             Long blockOperationId, @Size(max = 5000) List<String> unitCodes,
                             @Valid EquipmentWindow window, @Size(max = 200) List<Long> batchIds,
                             @Size(max = 200) List<Long> lotIds) {
    }

    @Schema(name = "HoldEquipmentWindow")
    public record EquipmentWindow(@NotNull Long equipmentId, @NotNull OffsetDateTime from,
                                  @NotNull OffsetDateTime to) {
    }

    /** 放行选中的对象，必须写原因 */
    @Schema(name = "HoldReleaseRequest")
    public record ReleaseRequest(@NotEmpty List<Long> itemIds, @NotBlank @Size(max = 500) String remark) {
    }

    @Schema(name = "HoldView")
    public record HoldView(long id, String code, HoldStatus status, String source, String reasonCode,
                           String reasonLabel, String description, Long blockOperationId, String blockOperationCode,
                           String scopeNote, int itemCount, int heldCount, String createdBy, OffsetDateTime createdAt,
                           OffsetDateTime closedAt, int version) {
    }

    /**
     * 冻结对象。
     *
     * @param currentState 现在的状态：在制品是 WAITING / IN_PROCESS / HOLD_NG / DONE / SCRAPPED，生产批次是批次状态，
     *                     物料批次是质量状态
     * @param operationCode 在制品最后做过（或正在做）的工序
     */
    @Schema(name = "HoldItemView")
    public record HoldItemView(long id, TargetType targetType, long targetId, String targetCode, Long materialId,
                               String materialCode, String materialName, ItemStatus status, String currentState,
                               String operationCode, String batchCode, String releasedBy,
                               OffsetDateTime releasedAt, String releaseRemark, Long dispositionId,
                               String dispositionCode) {
    }

    @Schema(name = "HoldDetail")
    public record HoldDetail(HoldView hold, List<HoldItemView> items) {
    }

    // ---------- 选项 ----------

    @Schema(name = "QualityOperationOption")
    public record OperationOption(long id, String code, Map<String, String> names) {
    }

    @Schema(name = "QualityBatchOption")
    public record BatchOption(long id, String code, String status, String productCode, String productName) {
    }

    @Schema(name = "QualityLotOption")
    public record LotOption(long id, String lotNo, long materialId, String materialCode, String materialName,
                            String quality, BigDecimal qty, String unit) {
    }

    @Schema(name = "QualityEquipmentOption")
    public record EquipmentOption(long id, String code, String name) {
    }
}
