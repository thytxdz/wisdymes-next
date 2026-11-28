package com.wisdytech.mes.inventory;

/**
 * 仓库类型：原材料库、成品库（仓储管理），线边库（生产管理），上料点（生产管理，2026-11-26）。
 * <p>
 * 上料点也是一个库存位置：上了料还没用完的料记在上料点上（一套账）。上料点位置由 {@link Warehouses#feedingPointLocation}
 * 第一次上料时自动建，不在仓库页面里出现。
 */
public enum WarehouseKind { RAW, FINISHED, LINE_SIDE, FEEDING_POINT }
