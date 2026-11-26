package com.wisdytech.mes.inventory;

/** 批次的质量状态：放行、待检、冻结。还没有质量模块，收料时默认放行 */
public enum LotQuality { RELEASED, QUARANTINE, BLOCKED }
