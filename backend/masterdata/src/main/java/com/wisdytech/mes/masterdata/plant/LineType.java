package com.wisdytech.mes.masterdata.plant;

/**
 * 产线类型（系统字典 {@code masterdata.lineType}）：试制线可以直接加替代料，只对试制线生效（2026-11-08 决策）。
 */
enum LineType {
    /** 量产线 */
    PRODUCTION,
    /** 试制线 */
    TRIAL
}
