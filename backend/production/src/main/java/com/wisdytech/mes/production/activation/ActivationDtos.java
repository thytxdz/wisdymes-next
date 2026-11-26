package com.wisdytech.mes.production.activation;

import com.wisdytech.mes.planning.BatchDirectory.BatchState;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 设备激活批次的入参和出参（2026-11-25）。
 */
public final class ActivationDtos {

    private ActivationDtos() {
    }

    /** 激活结束的原因 */
    public enum EndReason { REPLACED, CANCELLED, BATCH_WITHDRAWN, BATCH_COMPLETED, BATCH_DELETED }

    /**
     * @param lineId      只看这条产线的设备
     * @param operationId 只看能做这道工序的设备
     * @param keyword     设备编码或名称
     * @param activated   true 只看已激活的，false 只看没激活的，为空不限
     */
    public record ActivationSearch(Long lineId, Long operationId, String keyword, Boolean activated, Integer page,
                                   Integer size) {
    }

    public record ActivationLine(long id, String code, String name) {
    }

    public record ActivationOperation(long id, String code, Map<String, String> names) {
    }

    /**
     * 设备当前的激活。
     *
     * @param workOrderCode 匹配上的工单（批次 × 工单）
     */
    public record CurrentActivation(long id, long batchId, String batchCode, BatchState batchStatus,
                                    String orderCode, String productCode, String productName, String workOrderCode,
                                    ActivationOperation operation, ActivationLine line, String remark, String startedBy,
                                    OffsetDateTime startedAt) {
    }

    /**
     * 一台启用的设备和它当前的激活。
     *
     * @param lines      设备挂的工位所在的产线
     * @param operations 设备挂的工位做的工序
     * @param activation 当前激活，没有时为空
     */
    public record EquipmentActivationView(long equipmentId, String code, String name, List<ActivationLine> lines,
                                          List<ActivationOperation> operations, CurrentActivation activation) {
    }

    /** 查询条件里可选的产线和工序（来自启用设备挂的工位） */
    public record ActivationOptions(List<ActivationLine> lines, List<ActivationOperation> operations) {
    }

    /**
     * @param equipmentIds 要激活的设备：只返回这些设备都能激活的批次
     * @param keyword      批次号
     */
    public record ActivationCandidateSearch(List<Long> equipmentIds, String keyword) {
    }

    public record ActivationCandidate(long id, String code, BatchState status, String orderCode, String productCode,
                                String productName, BigDecimal quantity, String unit) {
    }

    /**
     * 激活：这些设备都改做这个批次（已有激活的被顶替），一台不行就全部不激活。
     */
    public record ActivateRequest(@NotEmpty @Size(max = 200) List<@NotNull Long> equipmentIds,
                                  @NotNull Long batchId, @Size(max = 500) String remark) {
    }

    /**
     * @param equipmentId 只看这台设备
     * @param batchId     只看这个批次
     */
    public record ActivationHistorySearch(Long equipmentId, Long batchId, Integer page, Integer size) {
    }

    public record ActivationHistoryView(long id, long equipmentId, String equipmentCode, String equipmentName, long batchId,
                              String batchCode, String workOrderCode, ActivationOperation operation, ActivationLine line,
                              String remark, String startedBy, OffsetDateTime startedAt, String endedBy,
                              OffsetDateTime endedAt, EndReason endReason) {
    }
}
