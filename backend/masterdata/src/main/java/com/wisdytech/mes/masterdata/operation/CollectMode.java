package com.wisdytech.mes.masterdata.operation;

/**
 * 设备过程参数的采集方式（系统字典 {@code masterdata.paramCollectMode}）。
 */
enum CollectMode {
    /** 按产品上报（离散工序，例如焊接、注液） */
    PER_UNIT,
    /** 按时间采样（连续工序，例如烘箱、涂布机），按时间段对应到产品 */
    SAMPLED
}
