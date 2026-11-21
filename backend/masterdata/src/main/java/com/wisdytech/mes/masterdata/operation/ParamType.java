package com.wisdytech.mes.masterdata.operation;

/**
 * 工序参数的类型（系统字典 {@code masterdata.paramType}，2026-11-19 决策）。
 */
enum ParamType {
    /** 产品结果参数：工序完成后对产品的测量/检验结果，可以参与 OK/NG 判定、做 SPC */
    PRODUCT_RESULT,
    /** 产品过程参数：生产中在线连续测量的产品特性，只按时间记录，不参与判定 */
    PRODUCT_PROCESS,
    /** 设备过程参数：设备施加条件的实际值，不参与判定 */
    EQUIPMENT_PROCESS,
    /** 设备设定参数：配方 / 设定值 */
    EQUIPMENT_SETTING
}
