package com.wisdytech.mes.planning;

/**
 * 批次开工（2026-11-25，端口）：生产执行在批次的第一个在制品诞生时调用。计划管理据此把批次、工单、订单从
 * "已下达"改成"生产中"，并记下批次的开工时间（之后撤回、恢复都看它）。重复调用没有副作用。
 */
public interface BatchLifecycle {

    /**
     * @param batchId     批次
     * @param workOrderId 在制品所属的工单
     */
    void markStarted(long batchId, long workOrderId);
}
