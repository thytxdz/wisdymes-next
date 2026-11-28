package com.wisdytech.mes.inventory;

import com.wisdytech.mes.platform.PageResult;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 库存和流水的查询（2026-11-26）。
 */
public interface StockQueries {

    PageResult<StockRow> search(StockSearch search);

    /** 某个仓库里某个批次的库存；没有记录时为空 */
    Optional<StockRow> find(long warehouseId, long lotId);

    /** 批次（按 ID），找不到的不返回 */
    List<LotInfo> lots(Collection<Long> lotIds);

    /** 按批次号找批次（不区分大小写，可能有几个物料用同一个批次号），按物料排序 */
    List<LotInfo> lotsByNo(String lotNo);

    /** 一个批次在各个仓库里的库存（结存大于 0 的），2026-11-26 质量报废用 */
    List<StockRow> stockOfLot(long lotId);

    /** 一个批次的流水，新的在前；warehouseId 为空时看全部仓库，最多 500 条 */
    List<MovementRow> movements(long lotId, Long warehouseId);

    /**
     * @param kind        只看这类仓库
     * @param warehouseId 只看这个仓库
     * @param keyword     批次号、供应商批次、物料编码或名称
     * @param includeZero 是否包括结存为 0 的（默认不包括）
     */
    @Schema(name = "StockSearch")
    record StockSearch(WarehouseKind kind, Long warehouseId, String keyword, Boolean includeZero, Integer page,
                       Integer size) {
    }

    /** 批次信息 */
    @Schema(name = "LotInfo")
    record LotInfo(long id, long materialId, String lotNo, String supplierLot, LocalDate mfgDate, LocalDate expiryDate,
                   LotQuality quality) {
    }

    /** 一行库存（数量是物料的基本单位） */
    @Schema(name = "StockRow")
    record StockRow(long warehouseId, String warehouseCode, String warehouseName, long lotId, String lotNo,
                    long materialId, String materialCode, String materialName, String unit, String supplierLot,
                    LocalDate mfgDate, LocalDate expiryDate, LotQuality quality, BigDecimal qty,
                    OffsetDateTime updatedAt) {
    }

    /** 一条流水 */
    @Schema(name = "StockMovementRow")
    record MovementRow(long id, MovementType type, long warehouseId, String warehouseCode, long lotId, String lotNo,
                       BigDecimal qtyDelta, BigDecimal qtyAfter, String refDocType, String refDocCode,
                       String reasonCode, String remark, String createdBy, OffsetDateTime createdAt) {
    }
}
