package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.CalendarDtos.CalendarDay;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.CalendarShift;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.CalendarView;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DayShift;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DayShiftInput;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DowntimeInput;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.DowntimeView;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.LineOption;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.LineRef;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.SaveDays;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.SaveWeekTemplate;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.Source;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.WeekOff;
import com.wisdytech.mes.masterdata.workforce.CalendarDtos.WeekTemplate;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.SiteProfile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产日历的业务规则（2026-11-24 决策）：
 * <ul>
 *   <li>某天某班次开不开：产线例外 &gt; 全厂例外 &gt; 周模板（周模板只记不生产的格子，新班次默认每天都开）；</li>
 *   <li>按规则实时计算，不预先生成每天一行；</li>
 *   <li>计划生产时间 = 班次 − 休息 − 停线时段；停线时段只用来归类，不拦截生产；</li>
 *   <li>生产日 = 班次开始那一天（夜班过零点还算前一天）。</li>
 * </ul>
 */
@Service
class CalendarService {

    static final String ENTITY_TEMPLATE = "masterdata.calendar";
    static final String ENTITY_DOWNTIME = "masterdata.calendarDowntime";
    /** 一次最多查多少天（月历视图前后补齐整周最多 42 天） */
    static final int MAX_DAYS = 62;

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final Dictionaries dictionaries;
    private final SiteProfile site;

    CalendarService(JdbcClient jdbc, AuditLog audit, Dictionaries dictionaries, SiteProfile site) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.dictionaries = dictionaries;
        this.site = site;
    }

    // ---------- 引用的数据 ----------

    private record ShiftDef(CalendarShift view, int start, int minutes, List<int[]> breaks) {
    }

    /** 启用的班次，带休息时段（相对班次开始的分钟数） */
    private List<ShiftDef> shiftDefs() {
        Map<Long, List<int[]>> breaks = new HashMap<>();
        jdbc.sql("select shift_id, start_time, end_time from masterdata.work_shift_break order by shift_id, sort_order")
                .query((rs, i) -> breaks.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new int[] {minuteOf(rs.getObject(2, LocalTime.class)),
                                WorkforceRefs.minutes(rs.getObject(2, LocalTime.class), rs.getObject(3, LocalTime.class))}))
                .list();
        return jdbc.sql("""
                        select id, code, name, start_time, end_time, color from masterdata.work_shift
                        where not deleted and enabled order by sort_order, start_time""")
                .query((rs, i) -> {
                    LocalTime start = rs.getObject(4, LocalTime.class);
                    LocalTime end = rs.getObject(5, LocalTime.class);
                    int s = minuteOf(start);
                    List<int[]> relative = new ArrayList<>();
                    for (int[] b : breaks.getOrDefault(rs.getLong(1), List.of())) {
                        relative.add(new int[] {Math.floorMod(b[0] - s, 1440), b[1]});
                    }
                    return new ShiftDef(new CalendarShift(rs.getLong(1), rs.getString(2), rs.getString(3), start, end,
                            rs.getString(6)), s, WorkforceRefs.minutes(start, end), relative);
                })
                .list();
    }

    @Transactional(readOnly = true)
    List<LineOption> lines() {
        return jdbc.sql("""
                        select id, code, name from masterdata.plant_unit
                        where kind = 'LINE' and not deleted and status <> 'DRAFT' order by sort_order, code""")
                .query((rs, i) -> new LineOption(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    private void checkLine(long lineId) {
        boolean exists = jdbc.sql("""
                        select count(*) from masterdata.plant_unit where id = :id and kind = 'LINE' and not deleted""")
                .param("id", lineId).query(Integer.class).single() > 0;
        if (!exists) {
            throw BusinessException.notFound("masterdata.calendar.lineNotFound", String.valueOf(lineId));
        }
    }

    // ---------- 周模板 ----------

    @Transactional(readOnly = true)
    WeekTemplate weekTemplate() {
        List<CalendarShift> shifts = shiftDefs().stream().map(ShiftDef::view).toList();
        return new WeekTemplate(shifts, weekOffs());
    }

    private List<WeekOff> weekOffs() {
        return jdbc.sql("select weekday, shift_id from masterdata.calendar_week_off order by weekday, shift_id")
                .query((rs, i) -> new WeekOff(rs.getInt(1), rs.getLong(2))).list();
    }

    @Transactional
    WeekTemplate saveWeekTemplate(SaveWeekTemplate request) {
        Set<Long> shiftIds = new HashSet<>();
        shiftDefs().forEach(s -> shiftIds.add(s.view().id()));
        Set<String> seen = new LinkedHashSet<>();
        for (WeekOff off : request.offs()) {
            if (!shiftIds.contains(off.shiftId())) {
                throw BusinessException.notFound("masterdata.calendar.shiftNotFound", String.valueOf(off.shiftId()));
            }
            seen.add(off.weekday() + ":" + off.shiftId());
        }
        List<WeekOff> before = weekOffs();
        jdbc.sql("delete from masterdata.calendar_week_off").update();
        for (String key : seen) {
            String[] parts = key.split(":");
            jdbc.sql("insert into masterdata.calendar_week_off (weekday, shift_id) values (:d, :s)")
                    .param("d", Integer.parseInt(parts[0])).param("s", Long.parseLong(parts[1])).update();
        }
        WeekTemplate after = weekTemplate();
        audit.record(ENTITY_TEMPLATE, 0L, AuditLog.UPDATE, "weekTemplate",
                Map.of("before", before, "after", after.offs()));
        return after;
    }

    // ---------- 按天查看 ----------

    private record DayException(LocalDate date, long shiftId, boolean working, String remark) {
    }

    private record Span(LocalDateTime from, LocalDateTime to) {
    }

    @Transactional(readOnly = true)
    CalendarView view(LocalDate from, LocalDate to, Long lineId) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BusinessException("masterdata.calendar.rangeInvalid", MAX_DAYS);
        }
        if (lineId != null) {
            checkLine(lineId);
        }
        List<ShiftDef> shifts = shiftDefs();
        Set<String> offs = new HashSet<>();
        weekOffs().forEach(o -> offs.add(o.weekday() + ":" + o.shiftId()));
        Map<String, DayException> siteExceptions = exceptions(from, to, null);
        Map<String, DayException> lineExceptions = lineId == null ? Map.of() : exceptions(from, to, lineId);

        // 停线时段：前后各多查一天（夜班跨零点）
        List<DowntimeView> downtimes = downtimes(from.minusDays(1), to.plusDays(1), lineId);
        List<Span> spans = downtimes.stream().map(d -> new Span(d.startAt(), d.endAt())).toList();

        List<CalendarDay> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            int weekday = day.getDayOfWeek().getValue();
            List<DayShift> dayShifts = new ArrayList<>();
            int planned = 0;
            int down = 0;
            for (ShiftDef s : shifts) {
                long id = s.view().id();
                String key = day + ":" + id;
                boolean templateWorking = !offs.contains(weekday + ":" + id);
                boolean working = templateWorking;
                Source source = Source.TEMPLATE;
                String remark = null;
                DayException e = lineExceptions.get(key);
                if (e == null) {
                    e = siteExceptions.get(key);
                    if (e != null) {
                        source = Source.SITE;
                    }
                } else {
                    source = Source.LINE;
                }
                if (e != null) {
                    working = e.working();
                    remark = e.remark();
                }
                int[] minutes = working ? plannedMinutes(day, s, spans) : new int[] {0, 0};
                planned += minutes[0];
                down += minutes[1];
                dayShifts.add(new DayShift(id, working, source, remark, minutes[0], minutes[1], templateWorking));
            }
            days.add(new CalendarDay(day, weekday, dayShifts, planned, down));
        }
        List<DowntimeView> visible = downtimes.stream()
                .filter(d -> !d.endAt().toLocalDate().isBefore(from) && !d.startAt().toLocalDate().isAfter(to))
                .toList();
        return new CalendarView(lineId, shifts.stream().map(ShiftDef::view).toList(), days, visible);
    }

    private Map<String, DayException> exceptions(LocalDate from, LocalDate to, Long lineId) {
        Map<String, DayException> result = new HashMap<>();
        String scope = lineId == null ? "line_id is null" : "line_id = :line";
        var spec = jdbc.sql("select work_date, shift_id, working, remark from masterdata.calendar_exception "
                        + "where work_date between :from and :to and " + scope)
                .param("from", from).param("to", to);
        if (lineId != null) {
            spec = spec.param("line", lineId);
        }
        spec.query((rs, i) -> new DayException(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getBoolean(3),
                        rs.getString(4)))
                .list().forEach(e -> result.put(e.date() + ":" + e.shiftId(), e));
        return result;
    }

    /**
     * 某天某班次的计划生产时间和停线占用：[计划分钟, 停线分钟]。
     * 先从班次里去掉休息，剩下的时段再和停线时段（合并后）求交集。
     */
    static int[] plannedMinutes(LocalDate day, ShiftDef shift, List<Span> downtimes) {
        LocalDateTime start = day.atStartOfDay().plusMinutes(shift.start());
        List<int[]> breaks = new ArrayList<>(shift.breaks());
        breaks.sort(Comparator.comparingInt(b -> b[0]));
        List<Span> working = new ArrayList<>();
        int cursor = 0;
        for (int[] b : breaks) {
            if (b[0] > cursor) {
                working.add(new Span(start.plusMinutes(cursor), start.plusMinutes(b[0])));
            }
            cursor = Math.max(cursor, b[0] + b[1]);
        }
        if (cursor < shift.minutes()) {
            working.add(new Span(start.plusMinutes(cursor), start.plusMinutes(shift.minutes())));
        }
        List<Span> merged = merge(downtimes);
        long total = 0;
        long down = 0;
        for (Span w : working) {
            total += ChronoUnit.MINUTES.between(w.from(), w.to());
            for (Span d : merged) {
                LocalDateTime a = w.from().isAfter(d.from()) ? w.from() : d.from();
                LocalDateTime b = w.to().isBefore(d.to()) ? w.to() : d.to();
                if (a.isBefore(b)) {
                    down += ChronoUnit.MINUTES.between(a, b);
                }
            }
        }
        return new int[] {(int) (total - down), (int) down};
    }

    private static List<Span> merge(List<Span> spans) {
        List<Span> sorted = new ArrayList<>(spans);
        sorted.sort(Comparator.comparing(Span::from));
        List<Span> result = new ArrayList<>();
        for (Span s : sorted) {
            if (!result.isEmpty() && !s.from().isAfter(result.getLast().to())) {
                Span last = result.removeLast();
                result.add(new Span(last.from(), s.to().isAfter(last.to()) ? s.to() : last.to()));
            } else {
                result.add(s);
            }
        }
        return result;
    }

    @Transactional
    CalendarView saveDays(SaveDays request) {
        if (request.lineId() != null) {
            checkLine(request.lineId());
        }
        Set<Long> shiftIds = new HashSet<>();
        shiftDefs().forEach(s -> shiftIds.add(s.view().id()));
        for (DayShiftInput s : request.shifts()) {
            if (!shiftIds.contains(s.shiftId())) {
                throw BusinessException.notFound("masterdata.calendar.shiftNotFound", String.valueOf(s.shiftId()));
            }
        }
        String user = CurrentUser.username();
        String remark = StringUtils.hasText(request.remark()) ? request.remark().strip() : null;
        Set<LocalDate> dates = new LinkedHashSet<>(request.dates());
        for (LocalDate date : dates) {
            for (DayShiftInput s : request.shifts()) {
                if (s.working() == null) {
                    var delete = jdbc.sql("delete from masterdata.calendar_exception where work_date = :d and shift_id = :s and "
                                    + (request.lineId() == null ? "line_id is null" : "line_id = :line"))
                            .param("d", date).param("s", s.shiftId());
                    if (request.lineId() != null) {
                        delete = delete.param("line", request.lineId());
                    }
                    delete.update();
                } else if (request.lineId() == null) {
                    jdbc.sql("""
                                    insert into masterdata.calendar_exception (work_date, shift_id, working, remark,
                                        updated_by, updated_at)
                                    values (:d, :s, :w, :r, :u, now())
                                    on conflict (work_date, shift_id) where line_id is null
                                    do update set working = excluded.working, remark = excluded.remark,
                                        updated_by = excluded.updated_by, updated_at = excluded.updated_at""")
                            .param("d", date).param("s", s.shiftId()).param("w", s.working()).param("r", remark)
                            .param("u", user).update();
                } else {
                    jdbc.sql("""
                                    insert into masterdata.calendar_exception (line_id, work_date, shift_id, working,
                                        remark, updated_by, updated_at)
                                    values (:line, :d, :s, :w, :r, :u, now())
                                    on conflict (line_id, work_date, shift_id) where line_id is not null
                                    do update set working = excluded.working, remark = excluded.remark,
                                        updated_by = excluded.updated_by, updated_at = excluded.updated_at""")
                            .param("line", request.lineId()).param("d", date).param("s", s.shiftId())
                            .param("w", s.working()).param("r", remark).param("u", user).update();
                }
            }
        }
        audit.record(ENTITY_TEMPLATE, request.lineId() == null ? 0L : request.lineId(), AuditLog.UPDATE, "days",
                Map.of("dates", dates, "shifts", request.shifts(), "remark", remark == null ? "" : remark));
        LocalDate first = dates.stream().min(LocalDate::compareTo).orElseThrow();
        LocalDate last = dates.stream().max(LocalDate::compareTo).orElseThrow();
        if (ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            last = first.plusDays(MAX_DAYS - 1);
        }
        return view(first, last, request.lineId());
    }

    // ---------- 停线时段 ----------

    /**
     * 和日期范围有交集的停线时段（按工厂时区）。lineId 为空时只返回全厂停线；
     * 不为空时返回全厂停线和包含这条产线的。
     */
    private List<DowntimeView> downtimes(LocalDate from, LocalDate to, Long lineId) {
        return allDowntimes(from, to).stream()
                .filter(d -> d.allLines() || lineId != null && d.lines().stream().anyMatch(l -> l.id() == lineId))
                .toList();
    }

    /** 列表页用：和日期范围有交集的全部停线时段（全厂和部分产线的都要） */
    @Transactional(readOnly = true)
    List<DowntimeView> allDowntimes(LocalDate from, LocalDate to) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366) {
            throw new BusinessException("masterdata.calendar.rangeInvalid", 366);
        }
        ZoneId zone = site.current().timeZone();
        OffsetDateTime start = from.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime end = to.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        Set<Long> ids = new HashSet<>(jdbc.sql("""
                        select id from masterdata.calendar_downtime
                        where not deleted and start_at < :end and end_at > :start""")
                .param("start", start).param("end", end).query(Long.class).list());
        Map<Long, DowntimeView> all = new LinkedHashMap<>();
        downtimesByIds(ids).forEach(d -> all.put(d.id(), d));
        return new ArrayList<>(all.values());
    }

    private List<DowntimeView> downtimesByIds(Set<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        ZoneId zone = site.current().timeZone();
        Map<Long, List<LineRef>> lines = new HashMap<>();
        jdbc.sql("""
                        select l.downtime_id, p.id, p.code, p.name
                        from masterdata.calendar_downtime_line l join masterdata.plant_unit p on p.id = l.line_id
                        where l.downtime_id in (:ids) order by p.sort_order, p.code""")
                .param("ids", ids)
                .query((rs, i) -> lines.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new LineRef(rs.getLong(2), rs.getString(3), rs.getString(4))))
                .list();
        return jdbc.sql("""
                        select id, start_at, end_at, all_lines, reason, remark, version from masterdata.calendar_downtime
                        where id in (:ids) order by start_at""")
                .param("ids", ids)
                .query((rs, i) -> {
                    long id = rs.getLong(1);
                    OffsetDateTime a = rs.getObject(2, OffsetDateTime.class);
                    OffsetDateTime b = rs.getObject(3, OffsetDateTime.class);
                    return new DowntimeView(id, a.atZoneSameInstant(zone).toLocalDateTime(),
                            b.atZoneSameInstant(zone).toLocalDateTime(), rs.getBoolean(4),
                            lines.getOrDefault(id, List.of()), rs.getString(5), rs.getString(6),
                            (int) ChronoUnit.MINUTES.between(a, b), rs.getInt(7));
                })
                .list();
    }

    private DowntimeView downtime(long id) {
        List<DowntimeView> found = downtimesByIds(Set.of(id));
        Boolean deleted = jdbc.sql("select deleted from masterdata.calendar_downtime where id = :id")
                .param("id", id).query(Boolean.class).optional().orElse(true);
        if (found.isEmpty() || deleted) {
            throw BusinessException.notFound("masterdata.calendar.downtimeNotFound", String.valueOf(id));
        }
        return found.getFirst();
    }

    @Transactional
    DowntimeView createDowntime(DowntimeInput input) {
        List<Long> lineIds = checkDowntime(input, null);
        long id = jdbc.sql("""
                        insert into masterdata.calendar_downtime (start_at, end_at, all_lines, reason, remark,
                            created_by, created_at, updated_by, updated_at)
                        values (:a, :b, :all, :reason, :remark, :u, now(), :u, now()) returning id""")
                .param("a", local(input.startAt())).param("b", local(input.endAt())).param("all", lineIds.isEmpty())
                .param("reason", input.reason().strip()).param("remark", blank(input.remark()))
                .param("u", CurrentUser.username())
                .query(Long.class).single();
        saveLines(id, lineIds);
        DowntimeView after = downtime(id);
        audit.record(ENTITY_DOWNTIME, id, AuditLog.CREATE, after.reason(), Map.of("after", after));
        return after;
    }

    @Transactional
    DowntimeView updateDowntime(long id, DowntimeInput input) {
        DowntimeView before = downtime(id);
        if (input.version() != null && input.version() != before.version()) {
            throw BusinessException.staleVersion();
        }
        List<Long> lineIds = checkDowntime(input, before);
        int updated = jdbc.sql("""
                        update masterdata.calendar_downtime set start_at = :a, end_at = :b, all_lines = :all,
                            reason = :reason, remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v and not deleted""")
                .param("a", local(input.startAt())).param("b", local(input.endAt())).param("all", lineIds.isEmpty())
                .param("reason", input.reason().strip()).param("remark", blank(input.remark()))
                .param("u", CurrentUser.username()).param("id", id).param("v", before.version())
                .update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        jdbc.sql("delete from masterdata.calendar_downtime_line where downtime_id = :id").param("id", id).update();
        saveLines(id, lineIds);
        DowntimeView after = downtime(id);
        audit.record(ENTITY_DOWNTIME, id, AuditLog.UPDATE, after.reason(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void deleteDowntime(long id) {
        DowntimeView before = downtime(id);
        jdbc.sql("""
                        update masterdata.calendar_downtime set deleted = true, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY_DOWNTIME, id, AuditLog.DELETE, before.reason(), Map.of("before", before));
    }

    /** 返回要停的产线（空 = 全厂） */
    private List<Long> checkDowntime(DowntimeInput input, DowntimeView before) {
        if (!input.endAt().isAfter(input.startAt())) {
            throw new BusinessException("masterdata.calendar.downtimeTimeInvalid");
        }
        if (ChronoUnit.MINUTES.between(input.startAt(), input.endAt()) > 31L * 24 * 60) {
            throw new BusinessException("masterdata.calendar.downtimeTooLong");
        }
        String reason = input.reason().strip();
        boolean sameReason = before != null && reason.equals(before.reason());
        if (!sameReason && !dictionaries.isReferenceable(WorkforcePermissions.DOWNTIME_REASON, reason)) {
            throw new BusinessException("masterdata.calendar.reasonInvalid", reason);
        }
        if (!Boolean.FALSE.equals(input.allLines())) {
            return List.of();
        }
        List<Long> ids = input.lineIds() == null ? List.of() : input.lineIds().stream().distinct().toList();
        if (ids.isEmpty()) {
            throw new BusinessException("masterdata.calendar.linesRequired");
        }
        ids.forEach(this::checkLine);
        return ids;
    }

    private void saveLines(long id, List<Long> lineIds) {
        for (Long line : lineIds) {
            jdbc.sql("insert into masterdata.calendar_downtime_line (downtime_id, line_id) values (:id, :line)")
                    .param("id", id).param("line", line).update();
        }
    }

    /** 工厂时区的当地时间 → 存库的时刻 */
    private OffsetDateTime local(java.time.LocalDateTime time) {
        return time.atZone(site.current().timeZone()).toOffsetDateTime();
    }

    private static int minuteOf(LocalTime t) {
        return t.toSecondOfDay() / 60;
    }

    private static String blank(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    // ---------- 给设备停机用（2026-11-29） ----------

    /**
     * 某个当地时刻是不是计划生产时间：落在某个班次里，这个班次那天生产，不在休息时间，也不在停线时段里。
     */
    @Transactional(readOnly = true)
    boolean plannedProductionAt(Long lineId, LocalDateTime local) {
        LocalDate date = local.toLocalDate();
        CalendarView v = view(date.minusDays(1), date, lineId);
        int now = local.getHour() * 60 + local.getMinute();
        List<ShiftDef> defs = shiftDefs();
        if (defs.isEmpty()) {
            // 还没设置班次：分不清，当作生产时间（不自动归为计划停机）
            return true;
        }
        for (ShiftDef s : defs) {
            int offset = Math.floorMod(now - s.start(), 1440);
            if (offset >= s.minutes()) {
                continue;
            }
            LocalDate day = now >= s.start() ? date : date.minusDays(1);
            long shiftId = s.view().id();
            boolean working = v.days().stream().filter(d -> d.date().equals(day))
                    .flatMap(d -> d.shifts().stream())
                    .anyMatch(x -> x.shiftId() == shiftId && x.working());
            if (!working) {
                return false;
            }
            for (int[] b : s.breaks()) {
                if (offset >= b[0] && offset < b[0] + b[1]) {
                    return false;
                }
            }
            return v.downtimes().stream().noneMatch(d -> !local.isBefore(d.startAt()) && local.isBefore(d.endAt()));
        }
        return false;
    }
}
