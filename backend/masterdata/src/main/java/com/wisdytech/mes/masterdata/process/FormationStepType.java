package com.wisdytech.mes.masterdata.process;

/** 化成分容工步的类型。 */
public enum FormationStepType {
    /** 静置 */
    REST,
    /** 恒流充电 */
    CC_CHARGE,
    /** 恒压充电 */
    CV_CHARGE,
    /** 恒流恒压充电 */
    CCCV_CHARGE,
    /** 恒流放电 */
    CC_DISCHARGE
}
