package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.AdjustInput;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateRotationGroup;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CycleUnit;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportAdjustRow;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportResult;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Ref;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.RotationGroupView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Roster;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.RosterCell;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.RosterRow;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.StepView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamChip;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateRotationGroup;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 轮班排班的业务规则（2026-11-22 决策）：
 * <ul>
 *   <li>班组不动，人在班组之间轮换；</li>
 *   <li>轮换组：一批人按同一个循环轮换（每一步是一天或一周，每一步在一个班组或休息），从开始日期起算；
 *   一个人只能在一个轮换组里；</li>
 *   <li>手工调整（单人单天，或从 Excel 粘贴）优先于规则，可以随时恢复按规则排；</li>
 *   <li>某人某天在哪个班组现算：手工调整 &gt; 轮换规则 &gt; 固定班组；不存每天的明细（产量、追溯以生产记录为准）。</li>
 * </ul>
 */
@Service
class RosterService {

    static final String ENTITY = "masterdata.roster";
    /** 一次最多看多少天的排班表 */
    static final int MAX_DAYS = 62;
    private static final Set<String> REST_WORDS = Set.of("休息", "休", "rest", "off", "-");

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final WorkforceRefs refs;
    private final MessageSource messages;

    RosterService(JdbcClient jdbc, AuditLog audit, WorkforceRefs refs, MessageSource messages) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.refs = refs;
        this.messages = messages;
    }

    // ---------- 轮换组 ----------

    @Transactional(readOnly = true)
    List<RotationGroupView> groups() {
        Map<Long, Ref> teams = refs.teams();
        Map<Long, String> colors = new HashMap<>();
        jdbc.sql("""
                        select t.id, s.color from masterdata.team t join masterdata.work_shift s on s.id = t.shift_id
                        where not t.deleted""")
                .query((rs, i) -> colors.put(rs.getLong(1), rs.getString(2))).list();
        Map<Long, List<StepView>> steps = new HashMap<>();
        jdbc.sql("select group_id, team_id from masterdata.rotation_step order by group_id, seq")
                .query((rs, i) -> {
                    Long teamId = (Long) rs.getObject(2);
                    Ref t = teamId == null ? null : teams.get(teamId);
                    return steps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new StepView(teamId,
                            t == null ? null : t.code(), t == null ? null : t.name(), colors.get(teamId)));
                })
                .list();
        Map<Long, List<EmployeeRef>> members = new HashMap<>();
        jdbc.sql("""
                        select m.group_id, e.id, e.employee_no, e.name from masterdata.rotation_member m
                        join masterdata.employee e on e.id = m.employee_id where not e.deleted order by e.employee_no""")
                .query((rs, i) -> members.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new EmployeeRef(rs.getLong(2), rs.getString(3), rs.getString(4))))
                .list();
        return jdbc.sql("""
                        select id, code, name, cycle_unit, start_date, remark, version from masterdata.rotation_group
                        where not deleted order by code""")
                .query((rs, i) -> new RotationGroupView(rs.getLong(1), rs.getString(2), rs.getString(3),
                        CycleUnit.valueOf(rs.getString(4)), rs.getObject(5, LocalDate.class),
                        steps.getOrDefault(rs.getLong(1), List.of()), members.getOrDefault(rs.getLong(1), List.of()),
                        rs.getString(6), rs.getInt(7)))
                .list();
    }

    @Transactional
    RotationGroupView createGroup(CreateRotationGroup r) {
        checkGroup(null, r.code(), r.steps(), r.memberIds());
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into masterdata.rotation_group (code, name, cycle_unit, start_date, remark, created_by,
                            created_at, updated_by, updated_at)
                        values (:code, :name, :unit, :start, :remark, :u, now(), :u, now()) returning id""")
                .param("code", r.code().strip()).param("name", r.name().strip()).param("unit", r.cycleUnit().name())
                .param("start", r.startDate()).param("remark", text(r.remark())).param("u", user)
                .query(Long.class).single();
        saveGroupChildren(id, r.steps(), r.memberIds());
        RotationGroupView created = group(id);
        audit.record(ENTITY, id, AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    RotationGroupView updateGroup(long id, UpdateRotationGroup r) {
        RotationGroupView before = group(id);
        checkGroup(id, r.code(), r.steps(), r.memberIds());
        int updated = jdbc.sql("""
                        update masterdata.rotation_group set code = :code, name = :name, cycle_unit = :unit,
                            start_date = :start, remark = :remark, version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id and version = :v and not deleted""")
                .param("code", r.code().strip()).param("name", r.name().strip()).param("unit", r.cycleUnit().name())
                .param("start", r.startDate()).param("remark", text(r.remark())).param("u", CurrentUser.username())
                .param("id", id).param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        saveGroupChildren(id, r.steps(), r.memberIds());
        RotationGroupView after = group(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void deleteGroup(long id) {
        RotationGroupView before = group(id);
        jdbc.sql("delete from masterdata.rotation_step where group_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.rotation_member where group_id = :id").param("id", id).update();
        jdbc.sql("update masterdata.rotation_group set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    /** 编码不重复；每一步的班组存在、没有停用；成员在职、不在别的轮换组里 */
    private void checkGroup(Long selfId, String code, List<Long> steps, List<Long> memberIds) {
        boolean exists = jdbc.sql("""
                        select exists (select 1 from masterdata.rotation_group where code = :code and not deleted
                                       and (cast(:id as bigint) is null or id <> :id))""")
                .param("code", code.strip()).param("id", selfId).query(Boolean.class).single();
        if (exists) {
            throw BusinessException.conflict("masterdata.rotation.codeDuplicated", code.strip());
        }
        Map<Long, Ref> teams = refs.teams();
        for (Long teamId : steps) {
            if (teamId == null) {
                continue;
            }
            Ref t = teams.get(teamId);
            if (t == null) {
                throw BusinessException.notFound("masterdata.rotation.teamNotFound", String.valueOf(teamId));
            }
            if (t.status() == DataStatus.INACTIVE) {
                throw new BusinessException("masterdata.rotation.teamInactive", t.code());
            }
        }
        if (steps.stream().allMatch(s -> s == null)) {
            throw new BusinessException("masterdata.rotation.allRest");
        }
        Map<Long, EmployeeRef> active = refs.activeEmployees();
        for (Long e : memberIds == null ? List.<Long>of() : memberIds) {
            if (!active.containsKey(e)) {
                throw new BusinessException("masterdata.rotation.memberInvalid", String.valueOf(e));
            }
            String other = jdbc.sql("""
                            select coalesce((select g.code from masterdata.rotation_member m
                                join masterdata.rotation_group g on g.id = m.group_id
                                where m.employee_id = :e and not g.deleted and (cast(:id as bigint) is null or g.id <> :id)
                                limit 1), '')""")
                    .param("e", e).param("id", selfId).query(String.class).single();
            if (!other.isEmpty()) {
                throw BusinessException.conflict("masterdata.rotation.memberTaken", active.get(e).employeeNo(), other);
            }
        }
    }

    private void saveGroupChildren(long id, List<Long> steps, List<Long> memberIds) {
        jdbc.sql("delete from masterdata.rotation_step where group_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.rotation_member where group_id = :id").param("id", id).update();
        for (int i = 0; i < steps.size(); i++) {
            jdbc.sql("insert into masterdata.rotation_step (group_id, seq, team_id) values (:g, :s, :t)")
                    .param("g", id).param("s", i + 1).param("t", steps.get(i)).update();
        }
        for (Long e : new LinkedHashSet<>(memberIds == null ? List.<Long>of() : memberIds)) {
            jdbc.sql("insert into masterdata.rotation_member (group_id, employee_id) values (:g, :e)")
                    .param("g", id).param("e", e).update();
        }
    }

    private RotationGroupView group(long id) {
        return groups().stream().filter(g -> g.id() == id).findFirst()
                .orElseThrow(() -> BusinessException.notFound("masterdata.rotation.notFound", String.valueOf(id)));
    }

    // ---------- 排班表 ----------

    /** 一段日期（最多 62 天）里每个在职人员每天在哪个班组 */
    @Transactional(readOnly = true)
    Roster roster(LocalDate from, LocalDate to) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw new BusinessException("masterdata.roster.rangeInvalid", MAX_DAYS);
        }
        List<LocalDate> days = from.datesUntil(to.plusDays(1)).toList();
        WorkforceRefs.Rules rules = refs.rules(from, to);
        Map<Long, Ref> groups = refs.rotationGroups();
        Map<Long, Long> groupOf = new HashMap<>();
        jdbc.sql("select employee_id, group_id from masterdata.rotation_member")
                .query((rs, i) -> groupOf.put(rs.getLong(1), rs.getLong(2))).list();
        Map<Long, Long> fixed = new HashMap<>();
        jdbc.sql("select id, team_id from masterdata.employee where not deleted and team_id is not null")
                .query((rs, i) -> fixed.put(rs.getLong(1), rs.getLong(2))).list();
        List<RosterRow> rows = new ArrayList<>();
        for (EmployeeRef e : refs.activeEmployees().values()) {
            List<RosterCell> cells = new ArrayList<>(days.size());
            for (LocalDate d : days) {
                WorkforceRefs.Placement p = rules.at(e.id(), d);
                cells.add(new RosterCell(p.teamId(), p.source(), p.remark()));
            }
            Long g = groupOf.get(e.id());
            rows.add(new RosterRow(e.id(), e.employeeNo(), e.name(), g, g == null || groups.get(g) == null ? null
                    : groups.get(g).name(), fixed.get(e.id()), cells));
        }
        List<TeamChip> teams = jdbc.sql("""
                        select t.id, t.code, t.name, s.id, s.name, s.color from masterdata.team t
                        left join masterdata.work_shift s on s.id = t.shift_id
                        where not t.deleted and t.status <> 'INACTIVE' order by s.sort_order nulls last, t.code""")
                .query((rs, i) -> new TeamChip(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4),
                        rs.getString(5), rs.getString(6)))
                .list();
        return new Roster(days, rows, teams);
    }

    /** 手工调整：一格一格改，或者恢复按规则排 */
    @Transactional
    void saveAdjustments(List<AdjustInput> items) {
        Map<Long, EmployeeRef> active = refs.activeEmployees();
        Map<Long, Ref> teams = refs.teams();
        for (AdjustInput a : items) {
            if (!active.containsKey(a.employeeId())) {
                throw new BusinessException("masterdata.roster.employeeInvalid", String.valueOf(a.employeeId()));
            }
            if (!Boolean.TRUE.equals(a.restore()) && a.teamId() != null) {
                Ref t = teams.get(a.teamId());
                if (t == null) {
                    throw BusinessException.notFound("masterdata.roster.teamNotFound", String.valueOf(a.teamId()));
                }
                if (t.status() == DataStatus.INACTIVE) {
                    throw new BusinessException("masterdata.roster.teamInactive", t.code());
                }
            }
        }
        String user = CurrentUser.username();
        for (AdjustInput a : items) {
            jdbc.sql("delete from masterdata.roster_adjust where employee_id = :e and work_date = :d")
                    .param("e", a.employeeId()).param("d", a.date()).update();
            if (!Boolean.TRUE.equals(a.restore())) {
                jdbc.sql("""
                                insert into masterdata.roster_adjust (employee_id, work_date, team_id, remark, updated_by,
                                    updated_at)
                                values (:e, :d, :t, :r, :u, now())""")
                        .param("e", a.employeeId()).param("d", a.date()).param("t", a.teamId())
                        .param("r", text(a.remark())).param("u", user).update();
            }
        }
        audit.record(ENTITY, 0L, AuditLog.UPDATE, "adjust", Map.of("items", items));
    }

    /** 从 Excel 粘贴：工号、日期、班组编码（"休息"或留空 = 休息）。有一行出错整批不导入 */
    @Transactional
    ImportResult importAdjustments(List<ImportAdjustRow> rows) {
        Locale locale = LocaleContextHolder.getLocale();
        Map<String, Long> employees = new HashMap<>();
        refs.activeEmployees().values().forEach(e -> employees.put(e.employeeNo().toLowerCase(), e.id()));
        Map<String, Long> teams = new HashMap<>();
        refs.teams().values().stream().filter(t -> t.status() != DataStatus.INACTIVE).forEach(t -> {
            teams.put(t.code().toLowerCase(), t.id());
            if (t.name() != null) {
                teams.putIfAbsent(t.name().toLowerCase(), t.id());
            }
        });
        List<String> errors = new ArrayList<>();
        Map<String, AdjustInput> items = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportAdjustRow row = rows.get(i);
            int line = i + 1;
            List<String> rowErrors = new ArrayList<>();
            String no = trim(row.employeeNo());
            Long employee = no == null ? null : employees.get(no.toLowerCase());
            if (employee == null) {
                rowErrors.add(msg("masterdata.roster.import.employeeNotFound", locale, no == null ? "" : no));
            }
            LocalDate date = trim(row.date()) == null ? null : EmployeeService.date(trim(row.date()));
            if (date == null) {
                rowErrors.add(msg("masterdata.roster.import.dateInvalid", locale, trim(row.date()) == null ? "" : row.date()));
            }
            String team = trim(row.team());
            Long teamId = null;
            if (team != null && !REST_WORDS.contains(team.toLowerCase())) {
                teamId = teams.get(team.toLowerCase());
                if (teamId == null) {
                    rowErrors.add(msg("masterdata.roster.import.teamNotFound", locale, team));
                }
            }
            if (rowErrors.isEmpty()) {
                String key = employee + "@" + date;
                if (!seen.add(key)) {
                    rowErrors.add(msg("masterdata.roster.import.duplicate", locale, no, date));
                } else {
                    items.put(key, new AdjustInput(employee, date, teamId, false, null));
                }
            }
            for (String error : rowErrors) {
                errors.add(msg("masterdata.employee.import.row", locale, line, error));
            }
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        saveAdjustments(List.copyOf(items.values()));
        return new ImportResult(items.size(), 0, List.of());
    }

    private String msg(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }

    private static String trim(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private static String text(String value) {
        return trim(value);
    }
}
