package com.wisdytech.mes.production;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 设备当前激活的批次（2026-11-25）。以后 EIP 进出站时用它决定产出属于哪个批次：
 * 设备激活了批次就用激活的；没有激活时按规则继承（见架构文档 2026-11-24 "设备激活批次"）。
 */
public interface EquipmentActivations {

    /** 设备当前的激活；没有激活时为空 */
    Optional<ActiveBatch> current(long equipmentId);

    /**
     * @param workOrderId 匹配上的工单（批次 × 工单里工序和产线都对得上的那个）
     * @param operationId 匹配上的工序
     * @param lineId      设备所在的产线（匹配上的工位的产线）
     */
    record ActiveBatch(long activationId, long equipmentId, long batchId, String batchCode, long workOrderId,
                       long operationId, long lineId, String startedBy, OffsetDateTime startedAt) {
    }
}
