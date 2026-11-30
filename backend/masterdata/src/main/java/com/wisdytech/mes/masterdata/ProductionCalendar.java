package com.wisdytech.mes.masterdata;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 生产日历的公开查询接口（2026-11-29，设备停机用）：某个时刻是不是计划生产时间、一段日期里有多少计划生产时间。
 * 时间都是工厂时区的当地时间；产线为空时按全厂日历算（非生产设备用）。
 */
public interface ProductionCalendar {

    /**
     * 这个时刻是不是计划生产时间：在某个生产的班次里、不在休息时间、不在停线时段里。
     * 不在任何班次里、班次不生产、休息、停线，都返回 false（这时设备停着算计划停机）。
     * 还没设置任何班次时返回 true（分不清，交给人判断）。
     */
    boolean isPlannedProduction(Long lineId, LocalDateTime local);

    /**
     * 日期范围（含两头，按生产日）里的计划生产分钟数 = 生产的班次 − 休息 − 停线时段。
     * 范围最多 62 天，超过会报错。
     */
    int plannedMinutes(Long lineId, LocalDate from, LocalDate to);
}
