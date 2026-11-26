package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.masterdata.WorkforceDirectory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * {@link WorkforceDirectory} 的实现：只读查询人员、技能、班组。
 */
@Component
class WorkforceDirectoryQueries implements WorkforceDirectory {

    private final JdbcClient jdbc;

    WorkforceDirectoryQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EmployeeRef> findByBadgeOrNo(String badgeOrNo) {
        if (!StringUtils.hasText(badgeOrNo)) {
            return Optional.empty();
        }
        String key = badgeOrNo.strip();
        Optional<EmployeeRef> byBadge = jdbc.sql("""
                        select id, employee_no, name, status from masterdata.employee
                        where badge_no = :k and not deleted""")
                .param("k", key).query(WorkforceDirectoryQueries::employee).optional();
        if (byBadge.isPresent()) {
            return byBadge;
        }
        return jdbc.sql("""
                        select id, employee_no, name, status from masterdata.employee
                        where employee_no = :k and not deleted""")
                .param("k", key).query(WorkforceDirectoryQueries::employee).optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EmployeeRef> findEmployees(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select id, employee_no, name, status from masterdata.employee where id in (:ids)")
                .param("ids", ids).query(WorkforceDirectoryQueries::employee).list();
    }

    @Override
    @Transactional(readOnly = true)
    public Qualification qualification(long employeeId, long operationId, LocalDate day) {
        Integer minLevel = jdbc.sql("select min_level from masterdata.operation_skill_rule where operation_id = :o")
                .param("o", operationId).query(Integer.class).optional().orElse(null);
        if (minLevel == null) {
            return Qualification.notRequired();
        }
        record Skill(int level, LocalDate from, LocalDate to) {
        }
        Optional<Skill> skill = jdbc.sql("""
                        select level, valid_from, valid_to from masterdata.employee_skill
                        where employee_id = :e and operation_id = :o""")
                .param("e", employeeId).param("o", operationId)
                .query((rs, i) -> new Skill(rs.getInt(1), rs.getObject(2, LocalDate.class),
                        rs.getObject(3, LocalDate.class)))
                .optional();
        if (skill.isEmpty()) {
            return new Qualification(false, "NO_SKILL", null, minLevel, null);
        }
        Skill s = skill.get();
        if (s.level() < minLevel) {
            return new Qualification(false, "LEVEL_LOW", s.level(), minLevel, s.to());
        }
        if (s.from() != null && day.isBefore(s.from())) {
            return new Qualification(false, "NOT_YET", s.level(), minLevel, s.to());
        }
        if (s.to() != null && day.isAfter(s.to())) {
            return new Qualification(false, "EXPIRED", s.level(), minLevel, s.to());
        }
        return new Qualification(true, null, s.level(), minLevel, s.to());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TeamRef> teamOnDuty(long operationId, long lineId, long shiftId) {
        // 限定了这条产线的班组优先于不限产线的班组
        return jdbc.sql("""
                        select t.id, t.code, t.name from masterdata.team t
                        join masterdata.team_operation o on o.team_id = t.id and o.operation_id = :op
                        where not t.deleted and t.status = 'ACTIVE' and t.shift_id = :shift
                          and (not exists (select 1 from masterdata.team_line l where l.team_id = t.id)
                               or exists (select 1 from masterdata.team_line l where l.team_id = t.id
                                          and l.line_id = :line))
                        order by (exists (select 1 from masterdata.team_line l where l.team_id = t.id)) desc, t.code
                        limit 1""")
                .param("op", operationId).param("shift", shiftId).param("line", lineId)
                .query((rs, i) -> new TeamRef(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TeamRef> findTeams(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select id, code, name from masterdata.team where id in (:ids)")
                .param("ids", ids)
                .query((rs, i) -> new TeamRef(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    private static EmployeeRef employee(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new EmployeeRef(rs.getLong(1), rs.getString(2), rs.getString(3), "ACTIVE".equals(rs.getString(4)));
    }
}
