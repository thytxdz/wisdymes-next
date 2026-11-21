package com.wisdytech.mes.masterdata.supplier;

/**
 * 供应商类型（2026-11-18 决策）：和物料类型对齐，是系统字典 {@code masterdata.supplierType}，
 * 客户只能改显示名称。一个供应商可以有多个类型（设备厂家经常也卖备件）。
 * 选供应商的地方按类型筛选：物料 → {@link #MATERIAL}，工装备件 → {@link #TOOLING_SPARE}，设备台账 → {@link #EQUIPMENT}。
 */
public enum SupplierType {
    /** 物料：原材料、辅料、包材、劳保这类采购件 */
    MATERIAL,
    /** 设备 */
    EQUIPMENT,
    /** 工装备件：工装（夹具、模具、治具）和设备备件 */
    TOOLING_SPARE
}
