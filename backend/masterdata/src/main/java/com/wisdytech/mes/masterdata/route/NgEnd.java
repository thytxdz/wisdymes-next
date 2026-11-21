package com.wisdytech.mes.masterdata.route;

/**
 * NG 分支走完以后怎么办。
 */
enum NgEnd {
    /** 回到来源那条线的某一步复测，有次数上限，超过就待处置 */
    RETURN,
    /** 结束为待处置：停下来等人判定降级、报废还是返工 */
    HOLD
}
