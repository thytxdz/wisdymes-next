package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateTeam;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.GenerateTeams;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.OperationRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Ref;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ShiftView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamFormOptions;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.TeamView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateTeam;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 班组的业务规则（2026-11-22 决策）：
 * <ul>
 *   <li>班组 = 工序组合 + 固定班次（例如匀涂白班），可以再限定产线（不填 = 所有产线）；</li>
 *   <li>同一道工序、同一个班次、同一条产线只能属于一个班组（停用的班组不算），所以生产记录的当班班组能直接算出来；</li>
 *   <li>启用前必填：名称、班次、至少一道工序；启用时工序要是启用的、班次没有停用；</li>
 *   <li>快速生成：同一组工序给每个班次各建一个班组；</li>
 *   <li>人员、轮换规则、排班调整用到的班组不能删除，可以停用。</li>
 * </ul>
 */
@Service
class TeamService {

    static final String ENTITY = "masterdata.team";
    private static final TypeReference<Map<String, Object>> EXT = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final WorkforceRefs refs;
    private final ShiftService shifts;
    private final JsonMapper json;

    TeamService(JdbcClient jdbc, AuditLog audit, WorkforceRefs refs, ShiftService shifts, JsonMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.refs = refs;
        this.shifts = shifts;
        this.json = json;
    }

    /** 数据库里的一个班组 */
    private record Row(long id, String code, String name, Long shiftId, Long leaderId, DataStatus status,
                       String remark, Map<String, Object> ext, int version, String updatedBy,
                       OffsetDateTime updatedAt, List<Long> operations, List<Long> lines) {
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<TeamView> list() {
        Lookup l = lookup();
        Map<Long, List<EmployeeRef>> members = refs.todayMembers();
        return rows(null).stream().map(r -> view(r, l, members.getOrDefault(r.id(), List.of()), false)).toList();
    }

    @Transactional(readOnly = true)
    TeamView get(long id) {
        Row r = load(id);
        return view(r, lookup(), refs.todayMembers().getOrDefault(id, List.of()), true);
    }

    @Transactional(readOnly = true)
    TeamFormOptions formOptions() {
        return new TeamFormOptions(shifts.list(), List.copyOf(refs.operations().values()),
                List.copyOf(refs.lines().values()), List.copyOf(refs.activeEmployees().values()));
    }

    // ---------- 保存 ----------

    @Transactional
    TeamView create(CreateTeam r) {
        DataStatus status = DataStatus.initial(r.activate());
        long id = insert(r.code(), r.name(), r.shiftId(), r.operationIds(), r.lineIds(), r.leaderId(), r.remark(),
                r.ext(), status);
        TeamView created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    List<TeamView> generate(GenerateTeams r) {
        Map<Long, ShiftView> shiftById = new HashMap<>();
        shifts.list().forEach(s -> shiftById.put(s.id(), s));
        DataStatus status = DataStatus.initial(r.activate());
        List<TeamView> created = new ArrayList<>();
        for (Long shiftId : new LinkedHashSet<>(r.shiftIds())) {
            ShiftView s = shiftById.get(shiftId);
            if (s == null) {
                throw BusinessException.notFound("masterdata.team.shiftNotFound", String.valueOf(shiftId));
            }
            long id = insert(r.codePrefix().strip() + "-" + s.code(), r.namePrefix().strip() + s.name(), shiftId,
                    r.operationIds(), r.lineIds(), null, null, null, status);
            TeamView view = get(id);
            audit.record(ENTITY, id, AuditLog.CREATE, view.code(), Map.of("after", view));
            created.add(view);
        }
        return created;
    }

    @Transactional
    TeamView update(long id, UpdateTeam r) {
        Row x = load(id);
        if (x.version() != r.version()) {
            throw BusinessException.staleVersion();
        }
        TeamView before = get(id);
        String code = r.code().strip();
        if (!x.code().equals(code)) {
            x.status().checkCodeChangeable();
            checkCode(code, id);
        }
        Lookup l = lookup();
        List<Long> operations = operations(r.operationIds(), l);
        List<Long> lines = lines(r.lineIds(), l);
        checkShift(r.shiftId(), x.shiftId(), l);
        checkLeader(r.leaderId(), x.leaderId());
        String name = text(r.name());
        completeness(name, r.shiftId(), operations).requireIfNotDraft(x.status());
        if (x.status() == DataStatus.ACTIVE) {
            checkActivatable(code, r.shiftId(), operations, l);
        }
        if (x.status() != DataStatus.INACTIVE) {
            checkOverlap(id, code, r.shiftId(), operations, lines, l);
        }
        int updated = jdbc.sql("""
                        update masterdata.team set code = :code, name = :name, shift_id = :shift, leader_id = :leader,
                            remark = :remark, ext = cast(:ext as jsonb), version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id and version = :v""")
                .param("code", code).param("name", name).param("shift", r.shiftId()).param("leader", r.leaderId())
                .param("remark", text(r.remark())).param("ext", json.writeValueAsString(r.ext() == null ? Map.of() : r.ext()))
                .param("u", CurrentUser.username()).param("id", id).param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        saveChildren(id, operations, lines);
        TeamView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Row x = load(id);
        x.status().checkDeletable();
        String usedBy = jdbc.sql("""
                        select coalesce(case
                            when exists (select 1 from masterdata.employee where team_id = :id and not deleted) then 'employee'
                            when exists (select 1 from masterdata.rotation_step s join masterdata.rotation_group g
                                         on g.id = s.group_id where s.team_id = :id and not g.deleted) then 'rotation'
                            when exists (select 1 from masterdata.roster_adjust where team_id = :id) then 'roster'
                        end, '')""")
                .param("id", id).query(String.class).single();
        usedBy = usedBy.isEmpty() ? null : usedBy;
        if (usedBy != null) {
            throw BusinessException.conflict("masterdata.team.usedBy." + usedBy, x.code());
        }
        TeamView before = get(id);
        jdbc.sql("delete from masterdata.team_operation where team_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.team_line where team_id = :id").param("id", id).update();
        jdbc.sql("update masterdata.team set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, x.code(), Map.of("before", before));
    }

    /** 批量启用：有一条没填完，整批都不启用 */
    @Transactional
    void activate(List<Long> ids) {
        List<Row> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(x -> batch.add(x.code(), completeness(x.name(), x.shiftId(), x.operations())));
        batch.orThrow();
        Lookup l = lookup();
        for (Row x : targets) {
            if (x.status() == DataStatus.ACTIVE) {
                continue;
            }
            checkActivatable(x.code(), x.shiftId(), x.operations(), l);
            checkOverlap(x.id(), x.code(), x.shiftId(), x.operations(), x.lines(), l);
            changeStatus(x, DataStatus.ACTIVE);
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Row x = load(id);
            if (x.status() != DataStatus.INACTIVE) {
                changeStatus(x, x.status().deactivate());
            }
        }
    }

    // ---------- 规则 ----------

    private long insert(String rawCode, String rawName, Long shiftId, List<Long> operationIds, List<Long> lineIds,
                        Long leaderId, String remark, Map<String, Object> ext, DataStatus status) {
        String code = rawCode.strip();
        checkCode(code, null);
        Lookup l = lookup();
        List<Long> operations = operations(operationIds, l);
        List<Long> lines = lines(lineIds, l);
        checkShift(shiftId, null, l);
        checkLeader(leaderId, null);
        String name = text(rawName);
        completeness(name, shiftId, operations).requireIfNotDraft(status);
        if (status == DataStatus.ACTIVE) {
            checkActivatable(code, shiftId, operations, l);
        }
        checkOverlap(null, code, shiftId, operations, lines, l);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into masterdata.team (code, name, shift_id, leader_id, status, remark, ext,
                            created_by, created_at, updated_by, updated_at)
                        values (:code, :name, :shift, :leader, :status, :remark, cast(:ext as jsonb), :u, now(), :u, now())
                        returning id""")
                .param("code", code).param("name", name).param("shift", shiftId).param("leader", leaderId)
                .param("status", status.name()).param("remark", text(remark))
                .param("ext", json.writeValueAsString(ext == null ? Map.of() : ext)).param("u", user)
                .query(Long.class).single();
        saveChildren(id, operations, lines);
        return id;
    }

    private static Completeness completeness(String name, Long shiftId, List<Long> operations) {
        return Completeness.check()
                .require("name", "masterdata.team.field.name", name)
                .require("shiftId", "masterdata.team.field.shift", shiftId)
                .require("operationIds", "masterdata.team.field.operation", operations.isEmpty() ? null : Boolean.TRUE);
    }

    private void checkCode(String code, Long selfId) {
        boolean exists = jdbc.sql("""
                        select exists (select 1 from masterdata.team where code = :code and not deleted
                                       and (cast(:id as bigint) is null or id <> :id))""")
                .param("code", code).param("id", selfId).query(Boolean.class).single();
        if (exists) {
            throw BusinessException.conflict("masterdata.team.codeDuplicated", code);
        }
    }

    /** 新选的班次要存在、没有停用；没换就不再检查 */
    private static void checkShift(Long shiftId, Long before, Lookup l) {
        if (shiftId == null || Objects.equals(shiftId, before)) {
            return;
        }
        ShiftView s = l.shifts().get(shiftId);
        if (s == null) {
            throw BusinessException.notFound("masterdata.team.shiftNotFound", String.valueOf(shiftId));
        }
        if (!s.enabled()) {
            throw new BusinessException("masterdata.team.shiftDisabled", s.code());
        }
    }

    /** 班组长要是在职人员（没换就不再检查） */
    private void checkLeader(Long leaderId, Long before) {
        if (leaderId == null || Objects.equals(leaderId, before)) {
            return;
        }
        if (!refs.activeEmployees().containsKey(leaderId)) {
            throw new BusinessException("masterdata.team.leaderInvalid", String.valueOf(leaderId));
        }
    }

    private static List<Long> operations(List<Long> ids, Lookup l) {
        if (ids == null) {
            return List.of();
        }
        for (Long id : ids) {
            if (!l.operations().containsKey(id)) {
                throw BusinessException.notFound("masterdata.team.operationNotFound", String.valueOf(id));
            }
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static List<Long> lines(List<Long> ids, Lookup l) {
        if (ids == null) {
            return List.of();
        }
        for (Long id : ids) {
            if (!l.lines().containsKey(id)) {
                throw BusinessException.notFound("masterdata.team.lineNotFound", String.valueOf(id));
            }
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static void checkActivatable(String code, Long shiftId, List<Long> operations, Lookup l) {
        ShiftView s = l.shifts().get(shiftId);
        if (s == null || !s.enabled()) {
            throw new BusinessException("masterdata.team.shiftDisabled", s == null ? String.valueOf(shiftId) : s.code());
        }
        for (Long id : operations) {
            OperationRef op = l.operations().get(id);
            if (op.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.team.operationNotActive", code, op.code());
            }
        }
    }

    /**
     * 同一道工序、同一个班次、同一条产线只能属于一个班组。没限定产线 = 所有产线，和任何产线都冲突。
     * 停用的班组不算。
     */
    private void checkOverlap(Long selfId, String code, Long shiftId, List<Long> operations, List<Long> lines,
                              Lookup l) {
        if (shiftId == null || operations.isEmpty()) {
            return;
        }
        for (Row other : rows(null)) {
            if (Objects.equals(other.id(), selfId) || other.status() == DataStatus.INACTIVE
                    || !Objects.equals(other.shiftId(), shiftId)) {
                continue;
            }
            Set<Long> sameOps = new HashSet<>(other.operations());
            sameOps.retainAll(operations);
            if (sameOps.isEmpty()) {
                continue;
            }
            boolean sameLine = lines.isEmpty() || other.lines().isEmpty()
                    || other.lines().stream().anyMatch(lines::contains);
            if (sameLine) {
                OperationRef op = l.operations().get(sameOps.iterator().next());
                throw BusinessException.conflict("masterdata.team.overlap", code, other.code(),
                        op == null ? "" : op.code());
            }
        }
    }

    // ---------- 读写 ----------

    private void saveChildren(long id, List<Long> operations, List<Long> lines) {
        jdbc.sql("delete from masterdata.team_operation where team_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.team_line where team_id = :id").param("id", id).update();
        for (int i = 0; i < operations.size(); i++) {
            jdbc.sql("insert into masterdata.team_operation (team_id, operation_id, sort_order) values (:t, :o, :s)")
                    .param("t", id).param("o", operations.get(i)).param("s", i).update();
        }
        for (Long line : lines) {
            jdbc.sql("insert into masterdata.team_line (team_id, line_id) values (:t, :l)")
                    .param("t", id).param("l", line).update();
        }
    }

    private List<Row> rows(Long id) {
        Map<Long, List<Long>> ops = new HashMap<>();
        jdbc.sql("""
                        select team_id, operation_id from masterdata.team_operation
                        where cast(:id as bigint) is null or team_id = :id order by team_id, sort_order""")
                .param("id", id)
                .query((rs, i) -> ops.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        Map<Long, List<Long>> lines = new HashMap<>();
        jdbc.sql("select team_id, line_id from masterdata.team_line where cast(:id as bigint) is null or team_id = :id")
                .param("id", id)
                .query((rs, i) -> lines.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        return jdbc.sql("""
                        select id, code, name, shift_id, leader_id, status, remark, ext::text, version, updated_by,
                               updated_at
                        from masterdata.team where not deleted and (cast(:id as bigint) is null or id = :id)
                        order by code""")
                .param("id", id)
                .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4),
                        (Long) rs.getObject(5), DataStatus.valueOf(rs.getString(6)), rs.getString(7),
                        json.readValue(rs.getString(8), EXT), rs.getInt(9), rs.getString(10),
                        rs.getObject(11, OffsetDateTime.class), ops.getOrDefault(rs.getLong(1), List.of()),
                        lines.getOrDefault(rs.getLong(1), List.of())))
                .list();
    }

    private Row load(long id) {
        List<Row> found = rows(id);
        if (found.isEmpty()) {
            throw BusinessException.notFound("masterdata.team.notFound", String.valueOf(id));
        }
        return found.getFirst();
    }

    private void changeStatus(Row x, DataStatus next) {
        int updated = jdbc.sql("""
                        update masterdata.team set status = :s, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("s", next.name()).param("u", CurrentUser.username()).param("id", x.id())
                .param("v", x.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.id(), AuditLog.UPDATE, x.code(),
                Map.of("before", Map.of("status", x.status()), "after", Map.of("status", next)));
    }

    private record Lookup(Map<Long, ShiftView> shifts, Map<Long, OperationRef> operations, Map<Long, Ref> lines,
                          Map<Long, String[]> employees) {
    }

    private Lookup lookup() {
        Map<Long, ShiftView> shiftMap = new HashMap<>();
        shifts.list().forEach(s -> shiftMap.put(s.id(), s));
        Map<Long, String[]> employees = new HashMap<>();
        jdbc.sql("select id, employee_no, name from masterdata.employee where not deleted")
                .query((rs, i) -> employees.put(rs.getLong(1), new String[] {rs.getString(2), rs.getString(3)}))
                .list();
        return new Lookup(shiftMap, refs.operations(), refs.lines(), employees);
    }

    private static TeamView view(Row r, Lookup l, List<EmployeeRef> members, boolean withMembers) {
        ShiftView s = r.shiftId() == null ? null : l.shifts().get(r.shiftId());
        String[] leader = r.leaderId() == null ? null : l.employees().get(r.leaderId());
        return new TeamView(r.id(), r.code(), r.name(), r.shiftId(), s == null ? null : s.code(),
                s == null ? null : s.name(), s == null ? null : s.color(),
                r.operations().stream().map(l.operations()::get).filter(Objects::nonNull).toList(),
                r.lines().stream().map(l.lines()::get).filter(Objects::nonNull).toList(), r.leaderId(),
                leader == null ? null : leader[0], leader == null ? null : leader[1], members.size(),
                withMembers ? members : List.of(), r.status(),
                completeness(r.name(), r.shiftId(), r.operations()).missingFields(), r.remark(), r.ext(),
                r.version(), r.updatedBy(), r.updatedAt());
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
