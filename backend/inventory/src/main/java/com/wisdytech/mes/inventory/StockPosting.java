package com.wisdytech.mes.inventory;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 过账（2026-11-26）：库存的任何变化都通过这里，一次调用里的全部移动在同一个事务里完成，每条写一行流水。
 * <ul>
 *   <li>数量是物料的基本单位；结存不能小于 0，不够就整批拒绝（{@code inventory.insufficient}），不会悄悄扣到 0；</li>
 *   <li>批次可以直接给 ID，也可以给"物料 + 批次号"（不存在就建，存在就用已有的）；</li>
 *   <li>仓库必须是启用的（流出可以是停用的仓库，把剩下的料挪走）；物料必须是启用的。</li>
 * </ul>
 */
public interface StockPosting {

    List<Posted> post(List<Movement> movements);

    /**
     * 按物料 + 批次号找批次，没有就建（放行状态）。已有的批次不改它的信息，只补空着的供应商批次、日期。
     */
    @Schema(name = "LotSpec")
    record LotSpec(long materialId, String lotNo, String supplierLot, LocalDate mfgDate, LocalDate expiryDate) {
    }

    /**
     * 一笔移动。
     *
     * @param lotId    已有批次的 ID；为空时用 {@code lot} 找或建
     * @param qtyDelta 正数流入、负数流出，不能为 0
     * @param ref      来源单据（流水里记录，查询时显示）
     */
    record Movement(MovementType type, long warehouseId, Long lotId, LotSpec lot, BigDecimal qtyDelta, DocRef ref,
                    String reasonCode, String remark) {
    }

    /** 来源单据：类型（例如 MATERIAL_REQUEST）、ID、单号、行 ID */
    record DocRef(String type, Long id, String code, Long lineId) {
    }

    /** 过账结果：流水 ID、批次、过账后的结存 */
    record Posted(long movementId, long warehouseId, long lotId, String lotNo, BigDecimal qtyAfter) {
    }
}
