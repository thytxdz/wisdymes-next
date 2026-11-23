package com.wisdytech.mes.masterdata.equipment;

/**
 * 设备的资产状态（全生命周期，系统字典 {@code masterdata.assetStatus}，2026-11-21 决策）。
 * 到货、验收、报废、处置是业务操作（节点），会改变状态；现在先手动改，每次改动记一条记录。
 */
public enum AssetStatus {
    /** 安装调试：到货以后、验收以前；可以生产（试产） */
    COMMISSIONING,
    /** 在用：验收以后 */
    IN_USE,
    /** 闲置 */
    IDLE,
    /** 报废：不能再挂工位 */
    SCRAPPED,
    /** 已处置：变卖、转让、报损以后 */
    DISPOSED;

    /** 报废、已处置的设备不能挂工位 */
    boolean mountable() {
        return this != SCRAPPED && this != DISPOSED;
    }
}
