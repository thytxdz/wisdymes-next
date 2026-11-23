package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.BreakInput;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.BreakView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CurrentShift;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SaveShifts;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ShiftInput;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ShiftView;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 班次的业务规则（2026-11-22 决策）：
 * <ul>
 *   <li>全厂统一；整张表一起保存（班次不多，在一个页面上直接改）；</li>
 *   <li>结束时间早于开始时间表示跨零点；启用的班次之间不能重叠（不要求铺满 24 小时）；</li>
 *   <li>休息时段要在班次时间范围内，互相不重叠；</li>
 *   <li>被班组用到的班次不能删除，可以停用（停用后新班组不能再选）；</li>
 *   <li>生产日 = 班次开始那一天。</li>
 * </ul>
 */
@Service
class ShiftService {

    static final String ENTITY = "masterdata.shift";

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final WorkforceRefs refs;

    ShiftService(JdbcClient jdbc, AuditLog audit, WorkforceRefs refs) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.refs = refs;
    }

    @Transactional(readOnly = true)
    List<ShiftView> list() {
        Map<Long, List<BreakView>> breaks = new HashMap<>();
        jdbc.sql("select shift_id, start_time, end_time from masterdata.work_shift_break order by shift_id, sort_order")
                .query((rs, i) -> breaks.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new BreakView(rs.getObject(2, LocalTime.class), rs.getObject(3, LocalTime.class))))
                .list();
        Map<Long, Integer> teams = new HashMap<>();
        jdbc.sql("select shift_id, count(*) from masterdata.team where not deleted and shift_id is not null group by 1")
                .query((rs, i) -> teams.put(rs.getLong(1), rs.getInt(2))).list();
        return jdbc.sql("""
                        select id, code, name, start_time, end_time, color, sort_order, enabled, remark, version
                        from masterdata.work_shift where not deleted order by sort_order, start_time""")
                .query((rs, i) -> {
                    long id = rs.getLong(1);
                    LocalTime start = rs.getObject(4, LocalTime.class);
                    LocalTime end = rs.getObject(5, LocalTime.class);
                    return new ShiftView(id, rs.getString(2), rs.getString(3), start, end, !end.isAfter(start),
                            WorkforceRefs.minutes(start, end), rs.getString(6), rs.getInt(7), rs.getBoolean(8),
                            breaks.getOrDefault(id, List.of()), teams.getOrDefault(id, 0), rs.getString(9),
                            rs.getInt(10));
                })
                .list();
    }

    @Transactional(readOnly = true)
    CurrentShift current() {
        ZonedDateTime now = refs.now();
        WorkforceRefs.ShiftAt at = refs.shiftAt(now.toLocalDateTime());
        WorkforceRefs.ShiftSpan s = at.shift();
        return new CurrentShift(s == null ? null : s.id(), s == null ? null : s.code(), s == null ? null : s.name(),
                at.productionDate(), now.toOffsetDateTime());
    }

    @Transactional
    List<ShiftView> save(SaveShifts request) {
        List<ShiftView> before = list();
        Map<Long, ShiftView> existing = new HashMap<>();
        before.forEach(s -> existing.put(s.id(), s));
        List<ShiftInput> inputs = request.shifts();
        check(inputs, existing);

        // 删掉列表里没有的班次（被班组、轮换规则用到的不能删）
        Set<Long> kept = new HashSet<>();
        inputs.stream().map(ShiftInput::id).filter(Objects::nonNull).forEach(kept::add);
        for (ShiftView old : before) {
            if (!kept.contains(old.id())) {
                if (old.teamCount() > 0) {
                    throw BusinessException.conflict("masterdata.shift.usedByTeam", old.code());
                }
                jdbc.sql("delete from masterdata.work_shift_break where shift_id = :id").param("id", old.id()).update();
                jdbc.sql("update masterdata.work_shift set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                        .param("u", CurrentUser.username()).param("id", old.id()).update();
            }
        }
        String user = CurrentUser.username();
        for (int i = 0; i < inputs.size(); i++) {
            ShiftInput s = inputs.get(i);
            boolean enabled = !Boolean.FALSE.equals(s.enabled());
            long id;
            if (s.id() == null) {
                id = jdbc.sql("""
                                insert into masterdata.work_shift (code, name, start_time, end_time, color, sort_order,
                                    enabled, remark, created_by, created_at, updated_by, updated_at)
                                values (:code, :name, :start, :end, :color, :sort, :enabled, :remark, :u, now(), :u, now())
                                returning id""")
                        .param("code", s.code().strip()).param("name", s.name().strip()).param("start", s.startTime())
                        .param("end", s.endTime()).param("color", blank(s.color())).param("sort", (i + 1) * 10)
                        .param("enabled", enabled).param("remark", blank(s.remark())).param("u", user)
                        .query(Long.class).single();
            } else {
                ShiftView old = existing.get(s.id());
                if (s.version() != null && s.version() != old.version()) {
                    throw BusinessException.staleVersion();
                }
                id = s.id();
                jdbc.sql("""
                                update masterdata.work_shift set code = :code, name = :name, start_time = :start,
                                    end_time = :end, color = :color, sort_order = :sort, enabled = :enabled,
                                    remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                                where id = :id""")
                        .param("code", s.code().strip()).param("name", s.name().strip()).param("start", s.startTime())
                        .param("end", s.endTime()).param("color", blank(s.color())).param("sort", (i + 1) * 10)
                        .param("enabled", enabled).param("remark", blank(s.remark())).param("u", user)
                        .param("id", id).update();
                jdbc.sql("delete from masterdata.work_shift_break where shift_id = :id").param("id", id).update();
            }
            List<BreakInput> breaks = s.breaks() == null ? List.of() : s.breaks();
            for (int b = 0; b < breaks.size(); b++) {
                jdbc.sql("""
                                insert into masterdata.work_shift_break (shift_id, start_time, end_time, sort_order)
                                values (:id, :start, :end, :sort)""")
                        .param("id", id).param("start", breaks.get(b).startTime())
                        .param("end", breaks.get(b).endTime()).param("sort", b).update();
            }
        }
        List<ShiftView> after = list();
        audit.record(ENTITY, 0L, AuditLog.UPDATE, "shifts", Map.of("before", before, "after", after));
        return after;
    }

    /** 编码不重复；启用的班次之间不重叠；休息在班次里面、互相不重叠 */
    private static void check(List<ShiftInput> inputs, Map<Long, ShiftView> existing) {
        Set<String> codes = new HashSet<>();
        for (ShiftInput s : inputs) {
            if (s.id() != null && !existing.containsKey(s.id())) {
                throw BusinessException.notFound("masterdata.shift.notFound", String.valueOf(s.id()));
            }
            if (!codes.add(s.code().strip().toUpperCase())) {
                throw new BusinessException("masterdata.shift.codeDuplicated", s.code().strip());
            }
            if (s.startTime().equals(s.endTime())) {
                throw new BusinessException("masterdata.shift.timeInvalid", s.code().strip());
            }
            int start = minuteOf(s.startTime());
            int length = WorkforceRefs.minutes(s.startTime(), s.endTime());
            List<int[]> spans = new ArrayList<>();
            for (BreakInput b : s.breaks() == null ? List.<BreakInput>of() : s.breaks()) {
                int from = Math.floorMod(minuteOf(b.startTime()) - start, 1440);
                int len = WorkforceRefs.minutes(b.startTime(), b.endTime());
                if (b.startTime().equals(b.endTime()) || from + len > length) {
                    throw new BusinessException("masterdata.shift.breakOutside", s.code().strip(),
                            hhmm(b.startTime()) + "-" + hhmm(b.endTime()));
                }
                for (int[] other : spans) {
                    if (from < other[1] && other[0] < from + len) {
                        throw new BusinessException("masterdata.shift.breakOverlap", s.code().strip());
                    }
                }
                spans.add(new int[] {from, from + len});
            }
        }
        List<ShiftInput> enabled = inputs.stream().filter(s -> !Boolean.FALSE.equals(s.enabled())).toList();
        for (int i = 0; i < enabled.size(); i++) {
            for (int j = i + 1; j < enabled.size(); j++) {
                if (overlap(enabled.get(i), enabled.get(j))) {
                    throw new BusinessException("masterdata.shift.overlap", enabled.get(i).code().strip(),
                            enabled.get(j).code().strip());
                }
            }
        }
    }

    /** 一天 1440 分钟的环上两段时间是否重叠 */
    private static boolean overlap(ShiftInput a, ShiftInput b) {
        int as = minuteOf(a.startTime());
        int al = WorkforceRefs.minutes(a.startTime(), a.endTime());
        int bs = minuteOf(b.startTime());
        int bl = WorkforceRefs.minutes(b.startTime(), b.endTime());
        for (int shift : new int[] {-1440, 0, 1440}) {
            int s = bs + shift;
            if (as < s + bl && s < as + al) {
                return true;
            }
        }
        return false;
    }

    private static int minuteOf(LocalTime t) {
        return t.toSecondOfDay() / 60;
    }

    private static String hhmm(LocalTime t) {
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    private static String blank(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
