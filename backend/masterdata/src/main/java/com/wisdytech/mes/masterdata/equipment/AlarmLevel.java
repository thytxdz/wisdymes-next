package com.wisdytech.mes.masterdata.equipment;

/** 设备告警的级别（2026-11-21 决策）；以后算 OEE、统计停机原因时区分停机和不停机。 */
public enum AlarmLevel {
    /** 提示 */
    INFO,
    /** 告警：设备不停机 */
    WARNING,
    /** 故障停机 */
    FAULT
}
