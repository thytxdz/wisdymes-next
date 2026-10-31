package com.wisdytech.mes.masterdata.material;

/**
 * 物料类型。界面上的名称用翻译键 {@code masterdata.material.type.<编码>}。
 */
public enum MaterialType {
    /** 原材料 */
    RAW,
    /** 半成品 */
    SEMI_FINISHED,
    /** 成品 */
    FINISHED,
    /** 辅料 */
    AUXILIARY,
    /** 包材 */
    PACKAGING
}
