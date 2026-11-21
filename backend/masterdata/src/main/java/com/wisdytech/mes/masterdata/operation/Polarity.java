package com.wisdytech.mes.masterdata.operation;

/**
 * 工序的极性（系统字典 {@code masterdata.polarity}）。电极段的涂布、辊压、分切分正负极，追溯和报表会按它看。
 */
public enum Polarity {
    /** 正极 */
    CATHODE,
    /** 负极 */
    ANODE,
    /** 不区分 */
    NONE
}
