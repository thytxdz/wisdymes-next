package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.CalendarDtos.CalendarView;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DowntimeInput;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DowntimeView;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.LineOption;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.SaveDays;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.SaveWeekTemplate;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.WeekTemplate;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.CALENDAR_EDIT;
import static com.wisdytech.mes.masterdata.workforce.WorkforcePermissions.CALENDAR_READ;

/**
 * 生产日历接口（2026-11-24 决策）：周模板、按天查看和修改（全厂或某条产线）、停线时段。
 */
@RestController
@RequestMapping("/api/masterdata/calendar")
class CalendarController {

    private final CalendarService service;

    CalendarController(CalendarService service) {
        this.service = service;
    }

    /** 一段日期每天每个班次开不开、计划生产多少分钟；lineId 为空看全厂 */
    @GetMapping
    @PreAuthorize("hasAuthority('" + CALENDAR_READ + "')")
    CalendarView view(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                      @RequestParam(required = false) Long lineId) {
        return service.view(from, to, lineId);
    }

    @GetMapping("/lines")
    @PreAuthorize("hasAuthority('" + CALENDAR_READ + "')")
    List<LineOption> lines() {
        return service.lines();
    }

    @GetMapping("/week-template")
    @PreAuthorize("hasAuthority('" + CALENDAR_READ + "')")
    WeekTemplate weekTemplate() {
        return service.weekTemplate();
    }

    @PutMapping("/week-template")
    @PreAuthorize("hasAuthority('" + CALENDAR_EDIT + "')")
    WeekTemplate saveWeekTemplate(@Valid @RequestBody SaveWeekTemplate request) {
        return service.saveWeekTemplate(request);
    }

    /** 批量改几天的班次开关（设成生产、不生产，或恢复默认） */
    @PutMapping("/days")
    @PreAuthorize("hasAuthority('" + CALENDAR_EDIT + "')")
    CalendarView saveDays(@Valid @RequestBody SaveDays request) {
        return service.saveDays(request);
    }

    @GetMapping("/downtimes")
    @PreAuthorize("hasAuthority('" + CALENDAR_READ + "')")
    List<DowntimeView> downtimes(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.allDowntimes(from, to);
    }

    @PostMapping("/downtimes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CALENDAR_EDIT + "')")
    DowntimeView createDowntime(@Valid @RequestBody DowntimeInput input) {
        return service.createDowntime(input);
    }

    @PutMapping("/downtimes/{id}")
    @PreAuthorize("hasAuthority('" + CALENDAR_EDIT + "')")
    DowntimeView updateDowntime(@PathVariable long id, @Valid @RequestBody DowntimeInput input) {
        return service.updateDowntime(id, input);
    }

    @DeleteMapping("/downtimes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + CALENDAR_EDIT + "')")
    void deleteDowntime(@PathVariable long id) {
        service.deleteDowntime(id);
    }
}
