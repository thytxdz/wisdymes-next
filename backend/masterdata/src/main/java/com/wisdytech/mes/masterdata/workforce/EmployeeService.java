package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.AddSkills;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.BatchField;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.BatchUpdateEmployees;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.CreateEmployee;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeFormOptions;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeStatus;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.EmployeeView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportEmployeeRow;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.ImportResult;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.OperationRef;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.Ref;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SaveSkillRules;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillInput;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillRuleInput;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillRuleView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillState;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.SkillView;
import com.wisdytech.mes.masterdata.workforce.WorkforceDtos.UpdateEmployee;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 人员和上岗资质的业务规则（2026-11-22 决策）：
 * <ul>
 *   <li>人员和登录账号是一套：要登录系统的人关联一个账号（一个账号只对应一个人），操作工可以只刷工牌；</li>
 *   <li>工号、工牌卡号不能重复；岗位是业务字典；固定班组 = 不轮班的人每天所在的班组；</li>
 *   <li>上岗资质 = 工序 + 等级 + 有效期；工序可以设"上岗资质要求"（最低等级、到期前多少天提醒）；</li>
 *   <li>从 Excel 粘贴导入：按工号匹配，已有的更新、没有的新增，空着的格子不改；有一行出错整批不导入。</li>
 * </ul>
 */
@Service
class EmployeeService {

    static final String ENTITY = "masterdata.employee";
    static final int DEFAULT_REMIND_DAYS = 30;
    private static final TypeReference<Map<String, Object>> EXT = new TypeReference<>() {
    };
    private static final Pattern CODE = Pattern.compile(WorkforceDtos.CODE_PATTERN);
    private static final Pattern DATE = Pattern.compile("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$");

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final WorkforceRefs refs;
    private final Dictionaries dictionaries;
    private final MessageSource messages;
    private final JsonMapper json;

    EmployeeService(JdbcClient jdbc, AuditLog audit, WorkforceRefs refs, Dictionaries dictionaries,
                    MessageSource messages, JsonMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.refs = refs;
        this.dictionaries = dictionaries;
        this.messages = messages;
        this.json = json;
    }

    private record Row(long id, String employeeNo, String name, String badgeNo, Long departmentId, String jobTitle,
                       String phone, LocalDate hireDate, EmployeeStatus status, Long teamId, Long userId,
                       String remark, Map<String, Object> ext, int version, String updatedBy,
                       OffsetDateTime updatedAt) {
    }

    private record Skill(long operationId, int level, LocalDate validFrom, LocalDate validTo, String certificateNo,
                         String remark) {
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<EmployeeView> list() {
        return views(rows(null));
    }

    @Transactional(readOnly = true)
    EmployeeView get(long id) {
        return views(List.of(load(id))).getFirst();
    }

    @Transactional(readOnly = true)
    EmployeeFormOptions formOptions() {
        List<Ref> teams = refs.teams().values().stream().filter(t -> t.status() != DataStatus.INACTIVE).toList();
        return new EmployeeFormOptions(List.copyOf(refs.departments().values()), teams,
                List.copyOf(refs.users().values()), List.copyOf(refs.operations().values()),
                List.copyOf(refs.rotationGroups().values()));
    }

    @Transactional(readOnly = true)
    List<SkillRuleView> skillRules() {
        Map<Long, OperationRef> ops = refs.operations();
        return jdbc.sql("select operation_id, min_level, remind_days from masterdata.operation_skill_rule")
                .query((rs, i) -> {
                    OperationRef op = ops.get(rs.getLong(1));
                    return new SkillRuleView(rs.getLong(1), op == null ? null : op.code(),
                            op == null ? Map.of() : op.names(), rs.getInt(2), rs.getInt(3));
                })
                .list().stream()
                .sorted((a, b) -> Objects.compare(a.operationCode(), b.operationCode(),
                        java.util.Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    // ---------- 保存 ----------

    @Transactional
    EmployeeView create(CreateEmployee r) {
        Row draft = new Row(0, r.employeeNo().strip(), r.name().strip(), text(r.badgeNo()), r.departmentId(),
                text(r.jobTitle()), text(r.phone()), r.hireDate(), r.status() == null ? EmployeeStatus.ACTIVE : r.status(),
                r.teamId(), r.userId(), text(r.remark()), r.ext() == null ? Map.of() : r.ext(), 0, null, null);
        check(draft, null);
        List<Skill> skills = skills(r.skills());
        long id = insert(draft);
        saveSkills(id, skills);
        EmployeeView created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, created.employeeNo(), Map.of("after", created));
        return created;
    }

    @Transactional
    EmployeeView update(long id, UpdateEmployee r) {
        Row x = load(id);
        if (x.version() != r.version()) {
            throw BusinessException.staleVersion();
        }
        EmployeeView before = get(id);
        Row next = new Row(id, r.employeeNo().strip(), r.name().strip(), text(r.badgeNo()), r.departmentId(),
                text(r.jobTitle()), text(r.phone()), r.hireDate(), r.status() == null ? x.status() : r.status(),
                r.teamId(), r.userId(), text(r.remark()), r.ext() == null ? Map.of() : r.ext(), x.version(), null, null);
        check(next, x);
        List<Skill> skills = skills(r.skills());
        write(next);
        saveSkills(id, skills);
        EmployeeView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.employeeNo(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Row x = load(id);
        boolean leader = jdbc.sql("select exists (select 1 from masterdata.team where leader_id = :id and not deleted)")
                .param("id", id).query(Boolean.class).single();
        if (leader) {
            throw BusinessException.conflict("masterdata.employee.isLeader", x.employeeNo());
        }
        EmployeeView before = get(id);
        jdbc.sql("delete from masterdata.employee_skill where employee_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.rotation_member where employee_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.roster_adjust where employee_id = :id").param("id", id).update();
        jdbc.sql("""
                        update masterdata.employee set deleted = true, user_id = null, badge_no = null,
                            updated_by = :u, updated_at = now() where id = :id""")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, x.employeeNo(), Map.of("before", before));
    }

    /** 批量修改部门、岗位、固定班组、在职状态、轮换组；只改 fields 里列出的 */
    @Transactional
    void batchUpdate(BatchUpdateEmployees r) {
        Set<BatchField> fields = Set.copyOf(r.fields());
        List<Row> targets = r.ids().stream().distinct().map(this::load).toList();
        if (fields.contains(BatchField.ROTATION_GROUP) && r.rotationGroupId() != null
                && !refs.rotationGroups().containsKey(r.rotationGroupId())) {
            throw BusinessException.notFound("masterdata.employee.rotationGroupNotFound",
                    String.valueOf(r.rotationGroupId()));
        }
        for (Row x : targets) {
            Row next = new Row(x.id(), x.employeeNo(), x.name(), x.badgeNo(),
                    fields.contains(BatchField.DEPARTMENT) ? r.departmentId() : x.departmentId(),
                    fields.contains(BatchField.JOB_TITLE) ? text(r.jobTitle()) : x.jobTitle(), x.phone(), x.hireDate(),
                    fields.contains(BatchField.STATUS) && r.status() != null ? r.status() : x.status(),
                    fields.contains(BatchField.TEAM) ? r.teamId() : x.teamId(), x.userId(), x.remark(), x.ext(),
                    x.version(), null, null);
            check(next, x);
            write(next);
            if (fields.contains(BatchField.ROTATION_GROUP)) {
                jdbc.sql("delete from masterdata.rotation_member where employee_id = :id").param("id", x.id()).update();
                if (r.rotationGroupId() != null) {
                    jdbc.sql("insert into masterdata.rotation_member (group_id, employee_id) values (:g, :e)")
                            .param("g", r.rotationGroupId()).param("e", x.id()).update();
                }
            }
            audit.record(ENTITY, x.id(), AuditLog.UPDATE, x.employeeNo(),
                    Map.of("batch", r.fields(), "after", get(x.id())));
        }
    }

    /** 给多个人加同一项资质：已经有这道工序的资质就更新 */
    @Transactional
    void addSkills(AddSkills r) {
        Skill skill = skills(List.of(r.skill())).getFirst();
        for (Long id : r.employeeIds().stream().distinct().toList()) {
            Row x = load(id);
            jdbc.sql("delete from masterdata.employee_skill where employee_id = :e and operation_id = :o")
                    .param("e", id).param("o", skill.operationId()).update();
            insertSkill(id, skill);
            audit.record(ENTITY, id, AuditLog.UPDATE, x.employeeNo(), Map.of("addSkill", r.skill()));
        }
    }

    @Transactional
    List<SkillRuleView> saveSkillRules(SaveSkillRules r) {
        Map<Long, OperationRef> ops = refs.operations();
        Set<Long> seen = new HashSet<>();
        for (SkillRuleInput rule : r.rules()) {
            if (!ops.containsKey(rule.operationId())) {
                throw BusinessException.notFound("masterdata.employee.operationNotFound",
                        String.valueOf(rule.operationId()));
            }
            if (!seen.add(rule.operationId())) {
                throw new BusinessException("masterdata.employee.ruleDuplicated", ops.get(rule.operationId()).code());
            }
        }
        List<SkillRuleView> before = skillRules();
        jdbc.sql("delete from masterdata.operation_skill_rule").update();
        for (SkillRuleInput rule : r.rules()) {
            jdbc.sql("""
                            insert into masterdata.operation_skill_rule (operation_id, min_level, remind_days)
                            values (:o, :l, :d)""")
                    .param("o", rule.operationId()).param("l", rule.minLevel() == null ? 2 : rule.minLevel())
                    .param("d", rule.remindDays() == null ? DEFAULT_REMIND_DAYS : rule.remindDays()).update();
        }
        List<SkillRuleView> after = skillRules();
        audit.record(ENTITY, 0L, AuditLog.UPDATE, "skillRules", Map.of("before", before, "after", after));
        return after;
    }

    // ---------- 从 Excel 粘贴导入 ----------

    @Transactional
    ImportResult importRows(List<ImportEmployeeRow> rows) {
        Locale locale = LocaleContextHolder.getLocale();
        Map<String, Long> departments = byCode(refs.departments());
        Map<String, Long> teams = byCode(refs.teams());
        Map<String, Long> users = byCode(refs.users());
        Map<String, String> jobs = new HashMap<>();
        dictionaries.options(WorkforcePermissions.JOB_TITLE).forEach(o -> {
            jobs.put(o.value().toLowerCase(), o.value());
            jobs.put(o.label().toLowerCase(), o.value());
        });
        Map<String, Row> existing = new HashMap<>();
        rows(null).forEach(x -> existing.put(x.employeeNo().toLowerCase(), x));

        List<String> errors = new ArrayList<>();
        List<Row[]> planned = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportEmployeeRow row = rows.get(i);
            int line = i + 1;
            List<String> rowErrors = new ArrayList<>();
            String no = trim(row.employeeNo());
            if (no == null) {
                rowErrors.add(msg("masterdata.employee.import.noRequired", locale));
            } else if (no.length() > 32 || !CODE.matcher(no).matches()) {
                rowErrors.add(msg("masterdata.employee.noInvalid", locale));
            } else if (!seen.add(no.toLowerCase())) {
                rowErrors.add(msg("masterdata.employee.import.duplicateInFile", locale, no));
            }
            Row old = no == null ? null : existing.get(no.toLowerCase());
            String name = trim(row.name());
            if (name == null && old == null) {
                rowErrors.add(msg("masterdata.employee.import.nameRequired", locale));
            }
            Long department = resolve(row.department(), departments, "masterdata.employee.import.departmentNotFound",
                    rowErrors, locale);
            Long team = resolve(row.team(), teams, "masterdata.employee.import.teamNotFound", rowErrors, locale);
            Long user = resolve(row.username(), users, "masterdata.employee.import.userNotFound", rowErrors, locale);
            String job = null;
            if (trim(row.jobTitle()) != null) {
                job = jobs.get(trim(row.jobTitle()).toLowerCase());
                if (job == null) {
                    rowErrors.add(msg("masterdata.employee.import.jobNotFound", locale, trim(row.jobTitle())));
                }
            }
            LocalDate hire = null;
            if (trim(row.hireDate()) != null) {
                hire = date(trim(row.hireDate()));
                if (hire == null) {
                    rowErrors.add(msg("masterdata.employee.import.dateInvalid", locale, trim(row.hireDate())));
                }
            }
            if (rowErrors.isEmpty()) {
                Row next = old == null
                        ? new Row(0, no, name, trim(row.badgeNo()), department, job, trim(row.phone()), hire,
                        EmployeeStatus.ACTIVE, team, user, trim(row.remark()), Map.of(), 0, null, null)
                        : new Row(old.id(), no, name == null ? old.name() : name, or(trim(row.badgeNo()), old.badgeNo()),
                        or(department, old.departmentId()), or(job, old.jobTitle()), or(trim(row.phone()), old.phone()),
                        or(hire, old.hireDate()), old.status(), or(team, old.teamId()), or(user, old.userId()),
                        or(trim(row.remark()), old.remark()), old.ext(), old.version(), null, null);
                try {
                    check(next, old);
                    planned.add(new Row[] {old, next});
                } catch (BusinessException e) {
                    rowErrors.add(msg(e.getCode(), locale, e.getArgs()));
                }
            }
            for (String error : rowErrors) {
                errors.add(msg("masterdata.employee.import.row", locale, line, error));
            }
        }
        // 文件里两行用了同一个工牌、账号也算错
        Map<String, Integer> badges = new HashMap<>();
        Map<Long, Integer> accounts = new HashMap<>();
        for (int i = 0; i < planned.size(); i++) {
            Row next = planned.get(i)[1];
            if (next.badgeNo() != null && badges.put(next.badgeNo().toLowerCase(), i) != null) {
                errors.add(msg("masterdata.employee.badgeDuplicated", locale, next.badgeNo()));
            }
            if (next.userId() != null && accounts.put(next.userId(), i) != null) {
                errors.add(msg("masterdata.employee.userTaken", locale, String.valueOf(next.userId())));
            }
        }
        if (!errors.isEmpty()) {
            return new ImportResult(0, 0, errors);
        }
        int created = 0;
        int updated = 0;
        for (Row[] pair : planned) {
            if (pair[0] == null) {
                long id = insert(pair[1]);
                audit.record(ENTITY, id, AuditLog.CREATE, pair[1].employeeNo(), Map.of("import", true));
                created++;
            } else {
                write(pair[1]);
                audit.record(ENTITY, pair[1].id(), AuditLog.UPDATE, pair[1].employeeNo(), Map.of("import", true));
                updated++;
            }
        }
        return new ImportResult(created, updated, List.of());
    }

    // ---------- 规则 ----------

    /** 工号、工牌、账号不重复；部门、班组、账号存在；新填的岗位是可选的字典值 */
    private void check(Row next, Row before) {
        Long selfId = before == null ? null : before.id();
        if (next.employeeNo().length() > 32 || !CODE.matcher(next.employeeNo()).matches()) {
            throw new BusinessException("masterdata.employee.noInvalid");
        }
        if (exists("employee_no", next.employeeNo(), selfId)) {
            throw BusinessException.conflict("masterdata.employee.noDuplicated", next.employeeNo());
        }
        if (next.badgeNo() != null && exists("badge_no", next.badgeNo(), selfId)) {
            throw BusinessException.conflict("masterdata.employee.badgeDuplicated", next.badgeNo());
        }
        if (next.userId() != null && !Objects.equals(next.userId(), before == null ? null : before.userId())) {
            if (!refs.users().containsKey(next.userId())) {
                throw BusinessException.notFound("masterdata.employee.userNotFound", String.valueOf(next.userId()));
            }
            boolean taken = jdbc.sql("""
                            select exists (select 1 from masterdata.employee where user_id = :u and not deleted
                                           and (cast(:id as bigint) is null or id <> :id))""")
                    .param("u", next.userId()).param("id", selfId).query(Boolean.class).single();
            if (taken) {
                throw BusinessException.conflict("masterdata.employee.userTaken", refs.users().get(next.userId()).code());
            }
        }
        if (next.departmentId() != null && !Objects.equals(next.departmentId(), before == null ? null : before.departmentId())
                && !refs.departments().containsKey(next.departmentId())) {
            throw BusinessException.notFound("masterdata.employee.departmentNotFound", String.valueOf(next.departmentId()));
        }
        if (next.teamId() != null && !Objects.equals(next.teamId(), before == null ? null : before.teamId())) {
            Ref team = refs.teams().get(next.teamId());
            if (team == null) {
                throw BusinessException.notFound("masterdata.employee.teamNotFound", String.valueOf(next.teamId()));
            }
            if (team.status() == DataStatus.INACTIVE) {
                throw new BusinessException("masterdata.employee.teamInactive", team.code());
            }
        }
        if (next.jobTitle() != null && !Objects.equals(next.jobTitle(), before == null ? null : before.jobTitle())
                && !dictionaries.isReferenceable(WorkforcePermissions.JOB_TITLE, next.jobTitle())) {
            throw new BusinessException("masterdata.employee.jobInvalid", next.jobTitle());
        }
    }

    private boolean exists(String column, String value, Long selfId) {
        return jdbc.sql("select exists (select 1 from masterdata.employee where lower(" + column + ") = lower(:v)"
                        + " and not deleted and (cast(:id as bigint) is null or id <> :id))")
                .param("v", value).param("id", selfId).query(Boolean.class).single();
    }

    private List<Skill> skills(List<SkillInput> inputs) {
        if (inputs == null) {
            return List.of();
        }
        Map<Long, OperationRef> ops = refs.operations();
        Map<Long, Skill> result = new LinkedHashMap<>();
        for (SkillInput s : inputs) {
            OperationRef op = ops.get(s.operationId());
            if (op == null) {
                throw BusinessException.notFound("masterdata.employee.operationNotFound", String.valueOf(s.operationId()));
            }
            if (s.validFrom() != null && s.validTo() != null && s.validFrom().isAfter(s.validTo())) {
                throw new BusinessException("masterdata.employee.skillDateInvalid", op.code());
            }
            if (result.put(s.operationId(), new Skill(s.operationId(), s.level() == null ? 2 : s.level(),
                    s.validFrom(), s.validTo(), text(s.certificateNo()), text(s.remark()))) != null) {
                throw new BusinessException("masterdata.employee.skillDuplicated", op.code());
            }
        }
        return List.copyOf(result.values());
    }

    // ---------- 读写 ----------

    private long insert(Row x) {
        String user = CurrentUser.username();
        return jdbc.sql("""
                        insert into masterdata.employee (employee_no, name, badge_no, department_id, job_title, phone,
                            hire_date, status, team_id, user_id, remark, ext, created_by, created_at, updated_by,
                            updated_at)
                        values (:no, :name, :badge, :dept, :job, :phone, :hire, :status, :team, :user, :remark,
                            cast(:ext as jsonb), :u, now(), :u, now())
                        returning id""")
                .param("no", x.employeeNo()).param("name", x.name()).param("badge", x.badgeNo())
                .param("dept", x.departmentId()).param("job", x.jobTitle()).param("phone", x.phone())
                .param("hire", x.hireDate()).param("status", x.status().name()).param("team", x.teamId())
                .param("user", x.userId()).param("remark", x.remark()).param("ext", json.writeValueAsString(x.ext()))
                .param("u", user).query(Long.class).single();
    }

    private void write(Row x) {
        int updated = jdbc.sql("""
                        update masterdata.employee set employee_no = :no, name = :name, badge_no = :badge,
                            department_id = :dept, job_title = :job, phone = :phone, hire_date = :hire,
                            status = :status, team_id = :team, user_id = :user, remark = :remark,
                            ext = cast(:ext as jsonb), version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("no", x.employeeNo()).param("name", x.name()).param("badge", x.badgeNo())
                .param("dept", x.departmentId()).param("job", x.jobTitle()).param("phone", x.phone())
                .param("hire", x.hireDate()).param("status", x.status().name()).param("team", x.teamId())
                .param("user", x.userId()).param("remark", x.remark()).param("ext", json.writeValueAsString(x.ext()))
                .param("u", CurrentUser.username()).param("id", x.id()).param("v", x.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
    }

    private void saveSkills(long id, List<Skill> skills) {
        jdbc.sql("delete from masterdata.employee_skill where employee_id = :id").param("id", id).update();
        skills.forEach(s -> insertSkill(id, s));
    }

    private void insertSkill(long id, Skill s) {
        jdbc.sql("""
                        insert into masterdata.employee_skill (employee_id, operation_id, level, valid_from, valid_to,
                            certificate_no, remark)
                        values (:e, :o, :l, :f, :t, :c, :r)""")
                .param("e", id).param("o", s.operationId()).param("l", s.level()).param("f", s.validFrom())
                .param("t", s.validTo()).param("c", s.certificateNo()).param("r", s.remark()).update();
    }

    private List<Row> rows(Long id) {
        return jdbc.sql("""
                        select id, employee_no, name, badge_no, department_id, job_title, phone, hire_date, status,
                               team_id, user_id, remark, ext::text, version, updated_by, updated_at
                        from masterdata.employee where not deleted and (cast(:id as bigint) is null or id = :id)
                        order by employee_no""")
                .param("id", id)
                .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        (Long) rs.getObject(5), rs.getString(6), rs.getString(7), rs.getObject(8, LocalDate.class),
                        EmployeeStatus.valueOf(rs.getString(9)), (Long) rs.getObject(10), (Long) rs.getObject(11),
                        rs.getString(12), json.readValue(rs.getString(13), EXT), rs.getInt(14), rs.getString(15),
                        rs.getObject(16, OffsetDateTime.class)))
                .list();
    }

    private Row load(long id) {
        List<Row> found = rows(id);
        if (found.isEmpty()) {
            throw BusinessException.notFound("masterdata.employee.notFound", String.valueOf(id));
        }
        return found.getFirst();
    }

    private List<EmployeeView> views(List<Row> rows) {
        Map<Long, OperationRef> ops = refs.operations();
        Map<Long, Ref> departments = refs.departments();
        Map<Long, Ref> teams = refs.teams();
        Map<Long, Ref> users = refs.users();
        Map<Long, Ref> groups = refs.rotationGroups();
        Map<Long, Long> groupOf = new HashMap<>();
        jdbc.sql("select employee_id, group_id from masterdata.rotation_member")
                .query((rs, i) -> groupOf.put(rs.getLong(1), rs.getLong(2))).list();
        Map<Long, Integer> remind = new HashMap<>();
        jdbc.sql("select operation_id, remind_days from masterdata.operation_skill_rule")
                .query((rs, i) -> remind.put(rs.getLong(1), rs.getInt(2))).list();
        Map<Long, List<Skill>> skills = new HashMap<>();
        jdbc.sql("""
                        select employee_id, operation_id, level, valid_from, valid_to, certificate_no, remark
                        from masterdata.employee_skill""")
                .query((rs, i) -> skills.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Skill(
                        rs.getLong(2), rs.getInt(3), rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class),
                        rs.getString(6), rs.getString(7))))
                .list();
        LocalDate today = refs.today();
        WorkforceRefs.Rules rules = refs.rules(today, today);
        List<EmployeeView> result = new ArrayList<>();
        for (Row x : rows) {
            List<SkillView> skillViews = skills.getOrDefault(x.id(), List.of()).stream().map(s -> {
                OperationRef op = ops.get(s.operationId());
                SkillState state = state(s, today, remind.getOrDefault(s.operationId(), DEFAULT_REMIND_DAYS));
                return new SkillView(s.operationId(), op == null ? null : op.code(),
                        op == null ? Map.of() : op.names(), s.level(), s.validFrom(), s.validTo(), s.certificateNo(),
                        s.remark(), state);
            }).toList();
            WorkforceRefs.Placement today0 = x.status() == EmployeeStatus.ACTIVE
                    ? rules.at(x.id(), today) : WorkforceRefs.Placement.NONE;
            Long groupId = groupOf.get(x.id());
            result.add(new EmployeeView(x.id(), x.employeeNo(), x.name(), x.badgeNo(), x.departmentId(),
                    name(departments, x.departmentId()), x.jobTitle(), x.phone(), x.hireDate(), x.status(),
                    x.teamId(), name(teams, x.teamId()), today0.teamId(), name(teams, today0.teamId()),
                    today0.source(), groupId, name(groups, groupId), x.userId(),
                    x.userId() == null || users.get(x.userId()) == null ? null : users.get(x.userId()).code(),
                    skillViews, (int) skillViews.stream().filter(s -> s.state() == SkillState.EXPIRED).count(),
                    (int) skillViews.stream().filter(s -> s.state() == SkillState.EXPIRING).count(), x.remark(),
                    x.ext(), x.version(), x.updatedBy(), x.updatedAt()));
        }
        return result;
    }

    static SkillState state(Skill s, LocalDate today, int remindDays) {
        if (s.validFrom() != null && s.validFrom().isAfter(today)) {
            return SkillState.NOT_STARTED;
        }
        if (s.validTo() == null) {
            return SkillState.VALID;
        }
        if (s.validTo().isBefore(today)) {
            return SkillState.EXPIRED;
        }
        return s.validTo().isBefore(today.plusDays(remindDays + 1L)) ? SkillState.EXPIRING : SkillState.VALID;
    }

    private static String name(Map<Long, Ref> refs, Long id) {
        Ref r = id == null ? null : refs.get(id);
        return r == null ? null : (r.name() == null ? r.code() : r.name());
    }

    private static Map<String, Long> byCode(Map<Long, Ref> refs) {
        Map<String, Long> result = new HashMap<>();
        refs.values().forEach(r -> result.put(r.code().toLowerCase(), r.id()));
        return result;
    }

    private Long resolve(String raw, Map<String, Long> byCode, String error, List<String> errors, Locale locale) {
        String value = trim(raw);
        if (value == null) {
            return null;
        }
        Long id = byCode.get(value.toLowerCase());
        if (id == null) {
            errors.add(msg(error, locale, value));
        }
        return id;
    }

    static LocalDate date(String text) {
        Matcher m = DATE.matcher(text);
        if (!m.matches()) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private String msg(String code, Locale locale, Object... args) {
        return messages.getMessage(code, args, code, locale);
    }

    private static <T> T or(T value, T fallback) {
        return value != null ? value : fallback;
    }

    private static String trim(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private static String text(String value) {
        return trim(value);
    }
}
