package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.ProductionCalendar;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * {@link ProductionCalendar} 的实现：直接用生产日历页面的同一套计算，保证两边算出来一样。
 */
@Component
class ProductionCalendarQueries implements ProductionCalendar {

    private final CalendarService calendar;

    ProductionCalendarQueries(CalendarService calendar) {
        this.calendar = calendar;
    }

    @Override
    public boolean isPlannedProduction(Long lineId, LocalDateTime local) {
        return calendar.plannedProductionAt(lineId, local);
    }

    @Override
    public int plannedMinutes(Long lineId, LocalDate from, LocalDate to) {
        return calendar.view(from, to, lineId).days().stream().mapToInt(CalendarDtos.CalendarDay::plannedMinutes).sum();
    }
}
