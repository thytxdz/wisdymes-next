package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CycleUnit;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.OperationRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Ref;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamSource;
import com.wisdytech.mes.platform.SiteProfile;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人员与班组各页面共用的查询：引用的数据（工序、产线、部门、账号……）和"某人某天在哪个班组"的计算。
 * <p>
 * 某人某天在哪个班组（2026-11-22 决策）：手工调整 &gt; 轮换组的规则 &gt; 人员上的固定班组；不存每天的明细。
 */
@Component
class WorkforceRefs {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final SiteProfile site;

    WorkforceRefs(JdbcClient jdbc, JsonMapper json, SiteProfile site) {
        this.jdbc = jdbc;
        this.json = json;
        this.site = site;
    }

    // ---------- 引用的数据 ----------

    Map<Long, OperationRef> operations() {
        Map<Long, OperationRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select o.id, o.code, o.names::text, o.status, o.area_id, a.name
                        from masterdata.operation o left join masterdata.plant_unit a on a.id = o.area_id
                        where not o.deleted order by o.sort_order, o.code""")
                .query((rs, i) -> new OperationRef(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        DataStatus.valueOf(rs.getString(4)), (Long) rs.getObject(5), rs.getString(6)))
                .list().forEach(o -> result.put(o.id(), o));
        return result;
    }

    Map<Long, Ref> lines() {
        return refs("""
                select id, code, name, status from masterdata.plant_unit
                where kind = 'LINE' and not deleted order by sort_order, code""");
    }

    Map<Long, Ref> departments() {
        return refs("""
                select id, code, name, status from platform.org_unit where not deleted order by sort_order, code""");
    }

    Map<Long, Ref> users() {
        return refs("""
                select id, username, display_name, case when enabled then 'ACTIVE' else 'INACTIVE' end
                from platform.user_account where not deleted order by username""");
    }

    Map<Long, Ref> teams() {
        return refs("select id, code, name, status from masterdata.team where not deleted order by code");
    }

    Map<Long, Ref> rotationGroups() {
        return refs("""
                select id, code, name, 'ACTIVE' from masterdata.rotation_group where not deleted order by code""");
    }

    /** 在职人员 */
    Map<Long, EmployeeRef> activeEmployees() {
        Map<Long, EmployeeRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, employee_no, name from masterdata.employee
                        where not deleted and status = 'ACTIVE' order by employee_no""")
                .query((rs, i) -> new EmployeeRef(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .list().forEach(e -> result.put(e.id(), e));
        return result;
    }

    private Map<Long, Ref> refs(String sql) {
        Map<Long, Ref> result = new LinkedHashMap<>();
        jdbc.sql(sql).query((rs, i) -> new Ref(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(r -> result.put(r.id(), r));
        return result;
    }

    Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }

    // ---------- 生产日 ----------

    /** 工厂时区的现在 */
    ZonedDateTime now() {
        return ZonedDateTime.now(site.current().timeZone());
    }

    /** 启用的班次：开始时间、时长（分钟） */
    record ShiftSpan(long id, String code, String name, LocalTime start, int minutes) {
    }

    List<ShiftSpan> enabledShifts() {
        return jdbc.sql("""
                        select id, code, name, start_time, end_time from masterdata.work_shift
                        where not deleted and enabled order by sort_order, start_time""")
                .query((rs, i) -> {
                    LocalTime start = rs.getObject(4, LocalTime.class);
                    LocalTime end = rs.getObject(5, LocalTime.class);
                    return new ShiftSpan(rs.getLong(1), rs.getString(2), rs.getString(3), start, minutes(start, end));
                })
                .list();
    }

    static int minutes(LocalTime start, LocalTime end) {
        int s = start.toSecondOfDay() / 60;
        int e = end.toSecondOfDay() / 60;
        return e > s ? e - s : e + 1440 - s;
    }

    /** 某个时刻在哪个班次、算哪个生产日（生产日 = 班次开始那一天；不在任何班次里时就是当天） */
    record ShiftAt(ShiftSpan shift, LocalDate productionDate) {
    }

    ShiftAt shiftAt(LocalDateTime local) {
        int now = local.toLocalTime().toSecondOfDay() / 60;
        for (ShiftSpan s : enabledShifts()) {
            int start = s.start().toSecondOfDay() / 60;
            int offset = Math.floorMod(now - start, 1440);
            if (offset < s.minutes()) {
                LocalDate day = now >= start ? local.toLocalDate() : local.toLocalDate().minusDays(1);
                return new ShiftAt(s, day);
            }
        }
        return new ShiftAt(null, local.toLocalDate());
    }

    /** 今天的生产日（夜班过了零点还算前一天） */
    LocalDate today() {
        return shiftAt(now().toLocalDateTime()).productionDate();
    }

    // ---------- 某人某天在哪个班组 ----------

    record Placement(Long teamId, TeamSource source, String remark) {
        static final Placement NONE = new Placement(null, null, null);
    }

    private record Group(long id, CycleUnit unit, LocalDate start, List<Long> steps) {
    }

    /** 一段日期里的排班规则，一次查出来，按人、按天算 */
    final class Rules {

        private final Map<Long, Long> fixedTeams = new HashMap<>();
        private final Map<Long, Group> groupOf = new HashMap<>();
        private final Map<Long, Map<LocalDate, Placement>> adjustments = new HashMap<>();

        Placement at(long employeeId, LocalDate day) {
            Placement adjust = adjustments.getOrDefault(employeeId, Map.of()).get(day);
            if (adjust != null) {
                return adjust;
            }
            Group g = groupOf.get(employeeId);
            if (g != null && !g.steps().isEmpty() && !day.isBefore(g.start())) {
                long days = ChronoUnit.DAYS.between(g.start(), day);
                long unit = g.unit() == CycleUnit.WEEK ? 7 : 1;
                int index = (int) Math.floorMod(days / unit, (long) g.steps().size());
                return new Placement(g.steps().get(index), TeamSource.ROTATION, null);
            }
            Long fixed = fixedTeams.get(employeeId);
            return fixed == null ? Placement.NONE : new Placement(fixed, TeamSource.FIXED, null);
        }
    }

    Rules rules(LocalDate from, LocalDate to) {
        Rules rules = new Rules();
        jdbc.sql("select id, team_id from masterdata.employee where not deleted and team_id is not null")
                .query((rs, i) -> rules.fixedTeams.put(rs.getLong(1), rs.getLong(2))).list();
        Map<Long, List<Long>> steps = new HashMap<>();
        jdbc.sql("select group_id, team_id from masterdata.rotation_step order by group_id, seq")
                .query((rs, i) -> steps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add((Long) rs.getObject(2)))
                .list();
        Map<Long, Group> groups = new HashMap<>();
        jdbc.sql("select id, cycle_unit, start_date from masterdata.rotation_group where not deleted")
                .query((rs, i) -> groups.put(rs.getLong(1), new Group(rs.getLong(1),
                        CycleUnit.valueOf(rs.getString(2)), rs.getObject(3, LocalDate.class),
                        steps.getOrDefault(rs.getLong(1), List.of()))))
                .list();
        jdbc.sql("select group_id, employee_id from masterdata.rotation_member")
                .query((rs, i) -> {
                    Group g = groups.get(rs.getLong(1));
                    if (g != null) {
                        rules.groupOf.put(rs.getLong(2), g);
                    }
                    return null;
                })
                .list();
        jdbc.sql("""
                        select employee_id, work_date, team_id, remark from masterdata.roster_adjust
                        where work_date between :from and :to""")
                .param("from", from).param("to", to)
                .query((rs, i) -> rules.adjustments.computeIfAbsent(rs.getLong(1), k -> new HashMap<>())
                        .put(rs.getObject(2, LocalDate.class),
                                new Placement((Long) rs.getObject(3), TeamSource.ADJUST, rs.getString(4))))
                .list();
        return rules;
    }

    /** 今天每个班组的成员（在职人员） */
    Map<Long, List<EmployeeRef>> todayMembers() {
        LocalDate today = today();
        Rules rules = rules(today, today);
        Map<Long, List<EmployeeRef>> result = new HashMap<>();
        for (EmployeeRef e : activeEmployees().values()) {
            Placement p = rules.at(e.id(), today);
            if (p.teamId() != null) {
                result.computeIfAbsent(p.teamId(), k -> new ArrayList<>()).add(e);
            }
        }
        return result;
    }
}
