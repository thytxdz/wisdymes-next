package com.wisdytech.mes.inventory;

/**
 * 库存移动类型（流水里记录）。2026-11-26 加了上料、下料、下料消耗、上料点调整；以后还有仓储收货、发料等。
 */
public enum MovementType {
    /** 期初导入 */
    INIT,
    /** 线边收料（领料、补料到线边库） */
    RECEIPT_TO_LINE,
    /** 线边退料（离开线边库，退回仓库） */
    RETURN_FROM_LINE,
    /** 调整 */
    ADJUST,
    /** 上料：线边库 → 上料点（两条流水：线边库出、上料点进） */
    LOAD_TO_POINT,
    /** 下料：上料点剩下的料 → 线边库 */
    UNLOAD_FROM_POINT,
    /** 下料时的消耗：上料点上"上料量 − 剩余量"的差额核销（扣料方式以后再定，现在这是唯一的消耗） */
    CONSUME_UNLOAD,
    /** 上料点库存调整（平账只动上料点；正常调整同时动线边库） */
    ADJUST_POINT,
    /** 质量报废：不良品处置把冻结的批次报废（2026-11-26） */
    QUALITY_SCRAP
}
