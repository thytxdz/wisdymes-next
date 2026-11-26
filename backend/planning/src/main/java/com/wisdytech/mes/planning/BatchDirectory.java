package com.wisdytech.mes.planning;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 批次的公开查询接口（2026-11-25）：生产管理激活批次、以后 EIP 进出站时用它查批次的状态和工序计划，
 * 不能直接查计划管理的表。
 */
public interface BatchDirectory {

    Optional<BatchSummary> find(long batchId);

    /** 按 ID 查，已删除的查不到 */
    List<BatchSummary> findAll(Collection<Long> batchIds);

    /**
     * 可以生产的批次（已下达、生产中），并且工序计划里有这些工序中的任何一道；按批次号排序，最多 limit 条。
     *
     * @param keyword      批次号，为空不限
     * @param operationIds 工序，为空不限
     */
    List<BatchSummary> searchOpen(String keyword, Collection<Long> operationIds, int limit);

    /** 批次的工序计划步骤（批次 × 工单 × 工艺流程步骤），按工单顺序、段、步骤排好 */
    Map<Long, List<BatchStep>> steps(Collection<Long> batchIds);

    enum BatchState { DRAFT, RELEASED, IN_PROGRESS, PAUSED, COMPLETED }

    /**
     * @param productId 订单的产品；批次不属于订单时是工单的物料
     * @param unit      数量的单位
     */
    record BatchSummary(long id, String code, BatchState status, Long orderId, String orderCode, Long productId,
                        String productCode, String productName, BigDecimal quantity, String unit) {
    }

    /**
     * 批次在一道工序上的计划。
     *
     * @param lineIds 这一段适用的产线，空表示不限
     */
    record BatchStep(long workOrderId, String workOrderCode, int workOrderSeq, int segmentNo, int seq,
                     long operationId, String operationCode, Map<String, String> operationNames,
                     List<Long> lineIds) {
    }
}
