package com.wisdytech.mes.masterdata.workforce;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 生产日历的入参出参（2026-11-24 决策）。
 */
final class CalendarDtos {

    private CalendarDtos() {
    }

    /** 某个格子（某天某班次）开不开是从哪里来的：周模板、全厂例外、产线例外 */
    enum Source { TEMPLATE, SITE, LINE }

    /** 日历用到的班次（启用的） */
    record CalendarShift(long id, String code, String name, LocalTime startTime, LocalTime endTime, String color) {
    }

    record LineOption(long id, String code, String name) {
    }

    // ---------- 周模板 ----------

    /** 周模板里不生产的格子 */
    record WeekOff(@Min(1) @Max(7) int weekday, long shiftId) {
    }

    record WeekTemplate(List<CalendarShift> shifts, List<WeekOff> offs) {
    }

    record SaveWeekTemplate(@NotNull @Valid List<WeekOff> offs) {
    }

    // ---------- 按天查看 ----------

    /**
     * 某天某个班次。
     *
     * @param plannedMinutes  计划生产时间 = 班次 − 休息 − 停线时段（不生产时为 0）
     * @param downtimeMinutes 停线时段占用的分钟数（不含休息）
     * @param templateWorking 周模板里这一格开不开（恢复默认后的样子）
     */
    record DayShift(long shiftId, boolean working, Source source, String remark, int plannedMinutes,
                    int downtimeMinutes, boolean templateWorking) {
    }

    record CalendarDay(LocalDate date, int weekday, List<DayShift> shifts, int plannedMinutes, int downtimeMinutes) {
    }

    record CalendarView(Long lineId, List<CalendarShift> shifts, List<CalendarDay> days,
                        List<DowntimeView> downtimes) {
    }

    /**
     * 批量改几天的班次开关。
     *
     * @param lineId 为空改全厂例外，不为空只改这条产线
     * @param shifts 每个班次：working 为 true/false 是设成生产/不生产，为 null 是恢复默认（删掉这一层的例外）
     */
    record SaveDays(Long lineId, @NotEmpty @Size(max = 400) List<LocalDate> dates,
                    @NotEmpty @Valid List<DayShiftInput> shifts, @Size(max = 200) String remark) {
    }

    record DayShiftInput(long shiftId, Boolean working) {
    }

    // ---------- 停线时段 ----------

    @Schema(name = "CalendarLineRef")
    record LineRef(long id, String code, String name) {
    }

    /** 开始、结束时间是工厂时区的当地时间（和班次一样），不随浏览器所在时区变 */
    record DowntimeView(long id, LocalDateTime startAt, LocalDateTime endAt, boolean allLines, List<LineRef> lines,
                        String reason, String remark, int minutes, int version) {
    }

    /**
     * @param startAt  工厂时区的当地时间
     * @param allLines 为 true 全厂停线，lineIds 不用填；为 false 时 lineIds 至少一条
     * @param version  修改时带打开时的版本号
     */
    record DowntimeInput(@NotNull LocalDateTime startAt, @NotNull LocalDateTime endAt, Boolean allLines,
                         List<Long> lineIds, @NotBlank @Size(max = 32) String reason,
                         @Size(max = 500) String remark, Integer version) {
    }
}
