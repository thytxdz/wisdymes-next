package com.wisdytech.mes.planning;

import java.util.List;

/**
 * 事件（2026-11-25）：批次不能再生产了——撤回（回到草稿，或者随订单 / 工单撤回被删掉）、完工、删除。
 * 在同一个事务里同步发出，生产管理据此取消这些批次在设备上的激活。
 *
 * @param batchIds 涉及的批次
 * @param reason   原因
 */
public record BatchClosed(List<Long> batchIds, Reason reason) {

    public enum Reason { WITHDRAWN, COMPLETED, DELETED }
}
