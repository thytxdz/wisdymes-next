package com.wisdytech.mes.masterdata.material;

/**
 * 物料类型。是系统字典 {@code masterdata.materialType}：界面上的名称取自字典（客户可以在"字典配置"里改），
 * 默认名称的翻译键是 {@code dict.value.masterdata.materialType.<编码>}。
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
