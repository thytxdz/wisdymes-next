package com.wisdytech.mes.inventory;

/**
 * 库存移动类型（流水里记录）。以后还有上料（线边库 → 上料点）、下料、仓储收货、发料等。
 */
public enum MovementType {
    /** 期初导入 */
    INIT,
    /** 线边收料（领料、补料到线边库） */
    RECEIPT_TO_LINE,
    /** 线边退料（离开线边库，退回仓库） */
    RETURN_FROM_LINE,
    /** 调整 */
    ADJUST
}
