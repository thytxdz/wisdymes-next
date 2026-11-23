package com.wisdytech.mes.masterdata.bom;

/**
 * BOM 用途（2026-11-21 决策）。
 */
public enum BomUsage {
    /** 标准生产：正常的生产工单 */
    STANDARD,
    /** 返工：单独的返工工单，投入要返工的产品本身（所以子项可以等于父项），加上返工时新消耗的料 */
    REWORK
}
