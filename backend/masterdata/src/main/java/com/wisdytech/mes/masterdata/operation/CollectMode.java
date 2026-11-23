package com.wisdytech.mes.masterdata.operation;

/**
 * 产品特性、过程特性的采集方式（系统字典 {@code masterdata.paramCollectMode}）。
 */
enum CollectMode {
    /** 按产品：每卷 / 每颗 / 每件一个值（例如厚度、焊接压力）；只有这种产品特性能判 OK/NG、做 SPC */
    PER_UNIT,
    /** 连续测 / 按时间采样（例如在线面密度、烘箱温度、浆料温度曲线），按时间段对应到产品 */
    SAMPLED
}
