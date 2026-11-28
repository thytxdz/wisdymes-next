package com.wisdytech.mes.execution;

import java.util.Optional;

/**
 * 冻结检查端口（2026-11-26，质量模块第 1 批）：进站前问"这个在制品现在能不能进这道工序"。
 * 由质量模块实现（冻结单在 quality schema），execution 不依赖质量模块。
 * <p>
 * 设备事件（eip）和工位终端（mes-server）都在进站时调用，所以实现要快：按内存快照判断，快照最多晚几秒。
 */
public interface UnitHolds {

    /**
     * @param unitId      在制品 ID；新诞生的在制品还没有 ID，为空
     * @param batchId     在制品（或要诞生的在制品）的批次
     * @param workOrderId 工单
     * @param operationId 要进的工序
     * @return 拦住它的冻结单号；没有被冻结时为空
     */
    Optional<String> blocking(Long unitId, long batchId, long workOrderId, long operationId);
}
