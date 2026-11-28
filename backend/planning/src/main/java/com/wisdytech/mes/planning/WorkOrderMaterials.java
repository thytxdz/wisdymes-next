package com.wisdytech.mes.planning;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 工单和它的物料需求（BOM 快照，下达时冻结）的公开查询接口（2026-11-26）：生产管理的领料、补料按它算计划需求，
 * 不能直接查计划管理的表。
 */
public interface WorkOrderMaterials {

    /** 工单；不存在或已删除时为空 */
    Optional<WorkOrderInfo> find(long workOrderId);

    /**
     * 可以领料的工单（已下达、生产中），按工单号倒序，最多 limit 条。
     *
     * @param keyword 工单号，为空不限
     * @param lineIds 只要工艺步骤经过这些产线之一的工单；为空不限
     */
    List<WorkOrderInfo> searchOpen(String keyword, java.util.Collection<Long> lineIds, int limit);

    /**
     * 工单的物料需求（BOM 快照的行），按行号排好。由下层工单生产的半成品行不返回（那是在制品转移，不是领料）。
     */
    List<MaterialNeed> needs(long workOrderId);

    /**
     * 上料校验用（2026-11-26）：工单 BOM 快照里有没有这个物料（主料或替代料）在这道工序投入。
     * BOM 行没选工序的也算（任何工序都能投）；operationId 为空时不看工序。
     */
    boolean consumes(long workOrderId, Long operationId, long materialId);

    /**
     * @param status    DRAFT、RELEASED、IN_PROGRESS、COMPLETED
     * @param materialId 工单生产的物料
     */
    record WorkOrderInfo(long id, String code, String status, long materialId, BigDecimal quantity, String unit) {

        /** 已下达、生产中的工单才能领料 */
        public boolean isOpen() {
            return "RELEASED".equals(status) || "IN_PROGRESS".equals(status);
        }
    }

    /**
     * BOM 快照的一行。
     *
     * @param operationId      这一行在哪道工序投入（BOM 行上没选工序时为空）
     * @param requiredQuantity 这个工单的需求量（行上的单位）
     */
    record MaterialNeed(long bomLineId, int lineNo, Long operationId, String operationCode, long materialId,
                        String materialCode, String materialName, BigDecimal requiredQuantity, String unit) {
    }
}
