package com.wisdytech.mes.masterdata;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 班次的公开查询接口（2026-11-25）：过站记录要带班次和生产日。全厂一套班次；生产日 = 班次开始的那一天
 * （夜班过了零点还算前一天）；不在任何班次里时就是当天。时间都是工厂时区的当地时间。
 */
public interface ShiftCatalog {

    /** 启用的班次，按排序 */
    List<ShiftSlot> enabled();

    /**
     * @param minutes 班次时长（分钟），跨零点的班次照样是正数
     */
    record ShiftSlot(long id, String code, LocalTime start, int minutes) {
    }

    /** 某个当地时刻在哪个班次（可能为空）、算哪个生产日 */
    record ShiftAt(ShiftSlot shift, LocalDate productionDate) {
    }

    /** 按给定的班次计算，不查数据库（调用方缓存了班次时用） */
    static ShiftAt locate(List<ShiftSlot> shifts, LocalDateTime local) {
        int now = local.toLocalTime().toSecondOfDay() / 60;
        for (ShiftSlot s : shifts) {
            int start = s.start().toSecondOfDay() / 60;
            if (Math.floorMod(now - start, 1440) < s.minutes()) {
                LocalDate day = now >= start ? local.toLocalDate() : local.toLocalDate().minusDays(1);
                return new ShiftAt(s, day);
            }
        }
        return new ShiftAt(null, local.toLocalDate());
    }
}
