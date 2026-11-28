package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.platform.data.DataStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 上料、下料、上料点库存、投料拦截的接口数据（2026-11-26）。数量都是物料的基本单位。
 */
final class FeedingDtos {

    private FeedingDtos() {
    }

    /**
     * 投料校验项。批次在线边库里、库存够永远拦截：一套账不允许负库存；没被质量冻结（2026-11-26）永远拦截：
     * 质量冻结不能被现场配置绕过；其他的在系统配置里设拦截 / 提醒 / 关闭（"批次是放行状态"现在只管待检）。
     */
    enum CheckCode {
        LOT_IN_LINE_STOCK, STOCK_ENOUGH, NOT_BLOCKED, QUALITY_RELEASED, NOT_EXPIRED, POINT_MATERIAL, ACTIVE_BATCH,
        BOM_MATERIAL;

        /** 不能在配置里改（永远拦截） */
        boolean fixed() {
            return this == LOT_IN_LINE_STOCK || this == STOCK_ENOUGH || this == NOT_BLOCKED;
        }
    }

    enum CheckLevel { BLOCK, WARN }

    enum LoadStatus { LOADED, UNLOADED }

    /** WRITE_OFF 平账：只改上料点，差额直接核销；TRANSFER 正常调整：差额和线边库互相挪 */
    enum AdjustMode { WRITE_OFF, TRANSFER }

    // ---------- 上料点 ----------

    @Schema(name = "FeedingEquipmentRef")
    record EquipmentRef(long id, String code, String name) {
    }

    /** 设备当前激活的批次（上料点有几台设备时取第一台激活了的） */
    @Schema(name = "FeedingBatchRef")
    record BatchRef(long batchId, String batchCode, long workOrderId, long equipmentId, String equipmentCode) {
    }

    @Schema(name = "FeedingAllowedMaterial")
    record AllowedView(Long materialId, String materialCode, String materialName, Long groupId, String groupCode,
                       String groupName) {
    }

    /**
     * 扫上料点后看到的：在哪、给哪道工序、当前的料、允许上什么料。
     *
     * @param warehouses 能给这个上料点供料的线边库（启用的、绑定了这条产线和这道工序的）
     */
    @Schema(name = "FeedingPointContext")
    record PointContext(long pointId, String pointCode, String pointName, String kind, DataStatus status, Long lineId,
                        String lineCode, String lineName, Long operationId, String operationCode,
                        Map<String, String> operationNames, List<EquipmentRef> equipment, BatchRef batch,
                        LoadView current, List<AllowedView> allowed, List<WarehouseRef> warehouses) {
    }

    @Schema(name = "FeedingWarehouseRef")
    record WarehouseRef(long id, String code, String name) {
    }

    /** 按批次号找到的批次（可能几个物料用同一个批次号），带它在供料线边库里的结存 */
    @Schema(name = "FeedingLotCandidate")
    record LotCandidate(long lotId, String lotNo, long materialId, String materialCode, String materialName,
                        String unit, LotQuality quality, LocalDate expiryDate, BigDecimal lineSideQty) {
    }

    // ---------- 上料、下料 ----------

    /**
     * 上料。上料点已经有料时就是换料：必须填旧批次的剩余量（旧的先下料，再上新的，同一个事务）。
     *
     * @param materialId        批次号对应几个物料时必须选
     * @param warehouseId       从哪个线边库取料；为空时取结存最多的那个
     * @param quantity          上料数量；为空时把线边库里这个批次全部上上去
     * @param previousRemaining 换料时旧批次的剩余量（退回线边库）
     */
    @Schema(name = "FeedingLoadRequest")
    record LoadRequest(@NotBlank @Size(max = 100) String pointCode, @NotBlank @Size(max = 100) String lotNo,
                       Long materialId, Long warehouseId, @Positive BigDecimal quantity,
                       @PositiveOrZero BigDecimal previousRemaining, @Size(max = 500) String remark) {
    }

    /** @param remaining 剩余量（退回线边库）；为空时 = 上料点上现在的数量 */
    @Schema(name = "FeedingUnloadRequest")
    record UnloadRequest(@NotNull Long loadId, @PositiveOrZero BigDecimal remaining, @Size(max = 500) String remark) {
    }

    @Schema(name = "FeedingCheckResult")
    record CheckResult(CheckCode code, CheckLevel level, String message) {
    }

    /**
     * @param replaced 换料时被换下来的旧批次
     * @param warnings 设成"提醒"的校验没通过的（已经上了）
     */
    @Schema(name = "FeedingLoadResult")
    record LoadResult(LoadView load, LoadView replaced, List<CheckResult> warnings) {
    }

    /**
     * 一次上料（时间窗）。
     *
     * @param currentQty   上料点上现在的数量
     * @param remainingQty 下料时的剩余量（退回线边库）
     * @param consumedQty  下料时的消耗 = 下料前的数量 − 剩余量
     */
    @Schema(name = "FeedingLoadView")
    record LoadView(long id, long pointId, String pointCode, String equipmentCodes, Long lineId, String lineName,
                    Long operationId, String operationCode, long warehouseId, String warehouseCode, long lotId,
                    String lotNo, long materialId, String materialCode, String materialName, String unit,
                    BigDecimal loadedQty, BigDecimal currentQty, BigDecimal remainingQty, BigDecimal consumedQty,
                    String batchCode, Long workOrderId, LoadStatus status, String remark, int version,
                    String loadedBy, OffsetDateTime loadedAt, String unloadedBy, OffsetDateTime unloadedAt) {
    }

    /**
     * @param status  LOADED = 上料点库存；为空 = 全部（投料记录）
     * @param keyword 上料点、批次号、物料编码
     * @param from    上料时间从
     * @param to      上料时间到
     */
    @Schema(name = "FeedingLoadSearch")
    record LoadSearch(LoadStatus status, String keyword, Long lineId, OffsetDateTime from, OffsetDateTime to,
                      Integer page, Integer size) {
    }

    // ---------- 上料点库存调整 ----------

    /** @param quantity 调整后的数量 */
    @Schema(name = "FeedingAdjustRequest")
    record AdjustRequest(@NotNull Integer version, @NotNull @PositiveOrZero BigDecimal quantity,
                         @NotNull AdjustMode mode, @NotBlank String reasonCode, @Size(max = 500) String remark) {
    }

    @Schema(name = "FeedingAdjustmentView")
    record AdjustmentView(long id, long loadId, AdjustMode mode, BigDecimal qtyBefore, BigDecimal qtyAfter,
                          String reasonCode, String reasonLabel, String remark, String createdBy,
                          OffsetDateTime createdAt) {
    }

    // ---------- 投料拦截记录 ----------

    @Schema(name = "FeedCheckRecordView")
    record CheckRecordView(long id, CheckLevel level, CheckCode checkCode, String message, String action,
                           String pointCode, String equipmentCode, Long lineId, String lineName, Long operationId,
                           String operationCode, String lotNo, Long materialId, String materialCode,
                           String materialName, String batchCode, String createdBy, OffsetDateTime createdAt) {
    }

    @Schema(name = "FeedCheckRecordSearch")
    record CheckRecordSearch(CheckLevel level, CheckCode checkCode, String keyword, OffsetDateTime from,
                             OffsetDateTime to, Integer page, Integer size) {
    }

    /** 校验项当前的设置（拦截 / 提醒 / 关闭） */
    @Schema(name = "FeedCheckSetting")
    record CheckSetting(CheckCode code, String mode, boolean fixed) {
    }
}
