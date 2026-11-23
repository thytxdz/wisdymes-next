package com.wisdytech.mes.masterdata.equipment;

/** 设备类别（系统字典 {@code masterdata.equipmentCategory}，2026-11-21 决策），放在设备型号上。 */
public enum EquipmentCategory {
    /** 生产：要选能做的工序，设备挂在工位上 */
    PRODUCTION,
    /** 检测：实验室仪器、离线检测设备 */
    INSPECTION,
    /** 环境：除湿机、空调 */
    ENVIRONMENT,
    /** 能源：电表、冷水机、空压机 */
    ENERGY,
    /** 辅助 */
    AUXILIARY
}
