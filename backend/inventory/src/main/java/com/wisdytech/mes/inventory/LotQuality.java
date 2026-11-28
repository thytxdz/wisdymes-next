package com.wisdytech.mes.inventory;

/** 批次的质量状态：放行、待检、冻结。收料时默认放行；质量模块通过 {@link LotQualityControl} 改（2026-11-26） */
public enum LotQuality { RELEASED, QUARANTINE, BLOCKED }
