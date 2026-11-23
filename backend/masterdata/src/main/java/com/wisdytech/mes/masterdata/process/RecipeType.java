package com.wisdytech.mes.masterdata.process;

/** 配方类型（2026-11-21 决策）。 */
public enum RecipeType {
    /** 参数配方：设备设定的设定值和允许范围、过程特性的允许范围 */
    PARAMETER,
    /** 匀浆制胶配方：物料配比、目标固含量、搅拌工步 */
    MIXING,
    /** 化成分容工步配方：充放电工步 */
    FORMATION
}
