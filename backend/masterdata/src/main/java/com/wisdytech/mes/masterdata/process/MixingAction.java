package com.wisdytech.mes.masterdata.process;

/** 匀浆制胶工步的动作。 */
public enum MixingAction {
    /** 投料 */
    FEED,
    /** 搅拌 */
    MIX,
    /** 投料并搅拌 */
    FEED_MIX,
    /** 抽真空 */
    VACUUM,
    /** 静置 */
    REST;

    boolean feeds() {
        return this == FEED || this == FEED_MIX;
    }
}
