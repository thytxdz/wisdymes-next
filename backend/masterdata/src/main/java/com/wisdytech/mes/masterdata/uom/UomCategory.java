package com.wisdytech.mes.masterdata.uom;

/**
 * 计量单位的类别（系统字典 {@code masterdata.uomCategory}）。同一类别里的单位按换算系数自动换算；
 * 包装类（卷、桶、箱……）没有通用换算，只能在物料上维护。
 */
enum UomCategory {
    /** 质量，基准 kg */
    MASS,
    /** 长度，基准 m */
    LENGTH,
    /** 面积，基准 m2 */
    AREA,
    /** 体积，基准 L */
    VOLUME,
    /** 数量，基准 pcs */
    COUNT,
    /** 时间，基准 s */
    TIME,
    /** 包装：没有通用换算 */
    PACKAGE
}
