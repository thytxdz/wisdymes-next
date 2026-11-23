package com.wisdytech.mes.masterdata.operation;

/**
 * 工序参数的类型（系统字典 {@code masterdata.paramType}，2026-11-21 决策：对齐客户的控制计划 / 特殊特性清单）。
 * 分法看测的是"已经产出的产品"还是"正在加工的中间状态"。
 */
enum ParamType {
    /** 产品特性：已经产出的产品的性质（按产品，或在线连续测已产出的部分，例如在线面密度）；放工艺标准 */
    PRODUCT,
    /** 过程特性：还没产出、正在加工的状态，包括设备条件和物料的中间状态（例如浆料温度）；放配方 */
    PROCESS,
    /** 设备设定：设定值；放配方 */
    SETTING
}
