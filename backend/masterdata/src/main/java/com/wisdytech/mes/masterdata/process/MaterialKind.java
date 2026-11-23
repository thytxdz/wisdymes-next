package com.wisdytech.mes.masterdata.process;

/** 匀浆制胶配方里物料的类别。 */
public enum MaterialKind {
    /** 活性物质（正极材料、石墨） */
    ACTIVE,
    /** 导电剂 */
    CONDUCTIVE,
    /** 粘结剂 */
    BINDER,
    /** 添加剂 */
    ADDITIVE,
    /** 胶液（制胶工序做出来的，带溶剂，要填固含量） */
    GLUE,
    /** 溶剂：不填配比，加入量按目标固含量算（一个配方最多一行） */
    SOLVENT
}
