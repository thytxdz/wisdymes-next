package com.wisdytech.mes.equipment.care;

import com.wisdytech.mes.equipment.care.CareDtos.AssetOption;
import com.wisdytech.mes.equipment.care.CareDtos.CareKind;
import com.wisdytech.mes.equipment.care.CareDtos.CarePlanView;
import com.wisdytech.mes.equipment.care.CareDtos.OverrideInput;
import com.wisdytech.mes.equipment.care.CareDtos.OverrideView;
import com.wisdytech.mes.equipment.care.CareDtos.PlanDetail;
import com.wisdytech.mes.equipment.care.CareDtos.PlanItemInput;
import com.wisdytech.mes.equipment.care.CareDtos.PlanItemView;
import com.wisdytech.mes.equipment.care.CareDtos.PlanSearch;
import com.wisdytech.mes.equipment.care.CareDtos.SavePlan;
import com.wisdytech.mes.equipment.care.CareDtos.ScheduleView;
import com.wisdytech.mes.equipment.care.CareDtos.TargetClassOption;
import com.wisdytech.mes.equipment.care.CareDtos.TriggerType;
import com.wisdytech.mes.equipment.care.CareDtos.ValueType;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.equipment.history.EquipmentDeclarations;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 检查计划的业务规则（2026-11-26 决策）：
 * <ul>
 *   <li>点检、保养、校验共用；计划 = 对象类别（设备型号 / 工装型号）+ 级别（只有保养，全厂统一的业务字典，
 *       和周期无关）+ 周期 + 项目。同一类别、同一级别可以有多个计划；</li>
 *   <li>点检可以"每个班次"，其他只能按日历周期；单台设备可以改周期或不做（例外）；</li>
 *   <li>草稿可以先不填完，启用前必填：名称、对象类别、周期（按日历时）、级别（保养时）、至少一个项目；</li>
 *   <li>启用后编码、类型、对象不能改；项目、周期可以改，已经生成的任务不受影响（任务里存的是当时的项目）；</li>
 *   <li>只有草稿能删除；停用后不再生成新任务。</li>
 * </ul>
 */
@Service
class CarePlanService {

    static final String ENTITY = "equipment.carePlan";
    private static final String COLUMNS = """
            id, code, name, kind, target_type, target_class_id, level, trigger_type, cycle_days, start_date,
            require_confirm, stop_required, status, remark, version, created_by, created_at, updated_by, updated_at""";

    private final JdbcClient jdbc;
    private final CareTargets targets;
    private final Dictionaries dictionaries;
    private final AuditLog audit;

    CarePlanService(JdbcClient jdbc, CareTargets targets, Dictionaries dictionaries, AuditLog audit) {
        this.jdbc = jdbc;
        this.targets = targets;
        this.dictionaries = dictionaries;
        this.audit = audit;
    }

    record Row(long id, String code, String name, CareKind kind, AssetType targetType, Long targetClassId,
               String level, TriggerType triggerType, Integer cycleDays, LocalDate startDate, boolean requireConfirm,
               boolean stopRequired, DataStatus status, String remark, int version, String createdBy,
               OffsetDateTime createdAt, String updatedBy, OffsetDateTime updatedAt) {
    }

    static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), rs.getString(3), CareKind.valueOf(rs.getString(4)),
                AssetType.valueOf(rs.getString(5)), (Long) rs.getObject(6), rs.getString(7),
                TriggerType.valueOf(rs.getString(8)), (Integer) rs.getObject(9), rs.getObject(10, LocalDate.class),
                rs.getBoolean(11), rs.getBoolean(12), DataStatus.valueOf(rs.getString(13)), rs.getString(14),
                rs.getInt(15), rs.getString(16), rs.getObject(17, OffsetDateTime.class), rs.getString(18),
                rs.getObject(19, OffsetDateTime.class));
    }

    static String columns() {
        return COLUMNS;
    }

    // ---------- 选项 ----------

    @Transactional(readOnly = true)
    List<TargetClassOption> classes(AssetType type, String keyword) {
        return targets.classes(type, keyword);
    }

    @Transactional(readOnly = true)
    List<AssetOption> assets(AssetType type, long classId) {
        return targets.assets(type, classId);
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<CarePlanView> search(PlanSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        Map<String, Object> params = new HashMap<>();
        params.put("kind", s.kind() == null ? null : s.kind().name());
        params.put("st", s.status() == null ? null : s.status().name());
        params.put("t", s.targetType() == null ? null : s.targetType().name());
        params.put("c", s.targetClassId());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        String where = " " + " " + """
                 where not deleted
                   and (cast(:kind as text) is null or kind = :kind)
                   and (cast(:st as text) is null or status = :st)
                   and (cast(:t as text) is null or target_type = :t)
                   and (cast(:c as bigint) is null or target_class_id = :c)
                   and (cast(:k as text) is null or upper(code) like :k or upper(coalesce(name, '')) like :k)""";
        long total = jdbc.sql("select count(*) from equipment.care_plan" + where).params(params)
                .query(Long.class).single();
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from equipment.care_plan" + where
                        + " order by code limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(CarePlanService::row).list();
        Map<Long, Integer> counts = itemCounts(rows.stream().map(Row::id).toList());
        Map<String, Optional<TargetClassOption>> cache = new HashMap<>();
        return new PageResult<>(rows.stream().map(r -> view(r, counts.getOrDefault(r.id(), 0), cache)).toList(),
                total, page, size);
    }

    @Transactional(readOnly = true)
    PlanDetail get(long id) {
        Row r = load(id);
        List<PlanItemView> items = items(id);
        List<OverrideView> overrides = jdbc.sql("""
                        select id, asset_id, asset_code, cycle_days, excluded from equipment.care_plan_override
                        where plan_id = :p order by asset_code""")
                .param("p", id)
                .query((rs, i) -> new OverrideView(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getBoolean(5)))
                .list();
        Map<Long, String> codes = new HashMap<>();
        if (r.targetClassId() != null) {
            targets.assets(r.targetType(), r.targetClassId()).forEach(a -> codes.put(a.id(), a.code()));
        }
        List<ScheduleView> schedules = jdbc.sql("""
                        select asset_id, last_done_at, next_due from equipment.care_schedule where plan_id = :p
                        order by next_due, asset_id""")
                .param("p", id)
                .query((rs, i) -> new ScheduleView(rs.getLong(1), codes.getOrDefault(rs.getLong(1),
                        String.valueOf(rs.getLong(1))), rs.getObject(2, OffsetDateTime.class),
                        rs.getObject(3, LocalDate.class)))
                .list();
        return new PlanDetail(view(r, items.size(), new HashMap<>()), items, overrides, schedules);
    }

    List<PlanItemView> items(long planId) {
        return jdbc.sql("""
                        select id, line_no, name, method, standard, value_type, unit, lower_limit, upper_limit
                        from equipment.care_plan_item where plan_id = :p order by line_no""")
                .param("p", planId)
                .query((rs, i) -> new PlanItemView(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), ValueType.valueOf(rs.getString(6)), rs.getString(7), rs.getBigDecimal(8),
                        rs.getBigDecimal(9)))
                .list();
    }

    private Map<Long, Integer> itemCounts(List<Long> ids) {
        Map<Long, Integer> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("select plan_id, count(*) from equipment.care_plan_item where plan_id in (:ids) group by plan_id")
                .param("ids", ids).query((rs, i) -> result.put(rs.getLong(1), rs.getInt(2))).list();
        return result;
    }

    private CarePlanView view(Row r, int itemCount, Map<String, Optional<TargetClassOption>> cache) {
        Optional<TargetClassOption> c = r.targetClassId() == null ? Optional.empty()
                : cache.computeIfAbsent(r.targetType() + ":" + r.targetClassId(),
                k -> targets.findClass(r.targetType(), r.targetClassId()));
        String levelLabel = r.level() == null ? null
                : dictionaries.label(EquipmentDeclarations.MAINTENANCE_LEVEL, r.level());
        return new CarePlanView(r.id(), r.code(), r.name(), r.kind(), r.targetType(), r.targetClassId(),
                c.map(TargetClassOption::code).orElse(null), c.map(TargetClassOption::name).orElse(null), r.level(),
                levelLabel, r.triggerType(), r.cycleDays(), r.startDate(), r.requireConfirm(), r.stopRequired(),
                r.status(), r.remark(), itemCount, completeness(r, itemCount).missingFields(), r.version(),
                r.createdBy(), r.createdAt(), r.updatedBy(), r.updatedAt());
    }

    static Completeness completeness(Row r, int itemCount) {
        return completeness(r.name(), r.targetClassId(), r.triggerType(), r.cycleDays(), r.kind(), r.level(), itemCount);
    }

    private static Completeness completeness(String name, Long classId, TriggerType trigger, Integer cycle,
                                             CareKind kind, String level, int itemCount) {
        Completeness c = Completeness.check()
                .require("name", "equipment.plan.field.name", name)
                .require("targetClassId", "equipment.plan.field.targetClassId", classId);
        if (trigger == TriggerType.CALENDAR) {
            c.require("cycleDays", "equipment.plan.field.cycleDays", cycle);
        }
        if (kind == CareKind.MAINTENANCE) {
            c.require("level", "equipment.plan.field.level", level);
        }
        return c.require("items", "equipment.plan.field.items", itemCount == 0 ? null : itemCount);
    }

    Row load(long id) {
        return jdbc.sql("select " + COLUMNS + " from equipment.care_plan where id = :id and not deleted")
                .param("id", id).query(CarePlanService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.plan.notFound"));
    }

    // ---------- 新建、修改、删除 ----------

    @Transactional
    PlanDetail create(SavePlan in) {
        Normalized n = normalize(in, null);
        DataStatus status = DataStatus.initial(in.activate());
        completeness(n.name(), in.targetClassId(), in.triggerType(), n.cycleDays(), in.kind(), n.level(),
                n.items().size()).requireIfNotDraft(status);
        checkCode(in.code().strip(), null);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into equipment.care_plan (code, name, kind, target_type, target_class_id, level,
                            trigger_type, cycle_days, start_date, require_confirm, stop_required, status, remark,
                            created_by, created_at, updated_by, updated_at)
                        values (:code, :name, :kind, :tt, :tc, :level, :trig, :cycle, :start, :rc, :sr, :st, :rm,
                            :u, now(), :u, now())
                        returning id""")
                .param("code", in.code().strip()).param("name", n.name()).param("kind", in.kind().name())
                .param("tt", in.targetType().name()).param("tc", in.targetClassId()).param("level", n.level())
                .param("trig", in.triggerType().name()).param("cycle", n.cycleDays()).param("start", in.startDate())
                .param("rc", Boolean.TRUE.equals(in.requireConfirm())).param("sr", Boolean.TRUE.equals(in.stopRequired()))
                .param("st", status.name()).param("rm", text(in.remark())).param("u", user)
                .query(Long.class).single();
        saveChildren(id, n);
        PlanDetail created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, in.code().strip(), Map.of("after", created));
        return created;
    }

    @Transactional
    PlanDetail update(long id, SavePlan in) {
        Row r = load(id);
        if (in.version() == null || in.version() != r.version()) {
            throw BusinessException.staleVersion();
        }
        String code = in.code().strip();
        if (r.status() != DataStatus.DRAFT) {
            if (!code.equals(r.code())) {
                r.status().checkCodeChangeable();
            }
            if (in.kind() != r.kind() || in.targetType() != r.targetType()
                    || !java.util.Objects.equals(in.targetClassId(), r.targetClassId())) {
                throw BusinessException.conflict("equipment.plan.targetLocked", r.code());
            }
        }
        if (!code.equals(r.code())) {
            checkCode(code, id);
        }
        PlanDetail before = get(id);
        Normalized n = normalize(in, r);
        completeness(n.name(), in.targetClassId(), in.triggerType(), n.cycleDays(), in.kind(), n.level(),
                n.items().size()).requireIfNotDraft(r.status());
        int updated = jdbc.sql("""
                        update equipment.care_plan set code = :code, name = :name, kind = :kind, target_type = :tt,
                            target_class_id = :tc, level = :level, trigger_type = :trig, cycle_days = :cycle,
                            start_date = :start, require_confirm = :rc, stop_required = :sr, remark = :rm,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("code", code).param("name", n.name()).param("kind", in.kind().name())
                .param("tt", in.targetType().name()).param("tc", in.targetClassId()).param("level", n.level())
                .param("trig", in.triggerType().name()).param("cycle", n.cycleDays()).param("start", in.startDate())
                .param("rc", Boolean.TRUE.equals(in.requireConfirm())).param("sr", Boolean.TRUE.equals(in.stopRequired()))
                .param("rm", text(in.remark())).param("u", CurrentUser.username()).param("id", id)
                .param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        jdbc.sql("delete from equipment.care_plan_item where plan_id = :id").param("id", id).update();
        jdbc.sql("delete from equipment.care_plan_override where plan_id = :id").param("id", id).update();
        saveChildren(id, n);
        if (in.triggerType() == TriggerType.SHIFT) {
            jdbc.sql("delete from equipment.care_schedule where plan_id = :id").param("id", id).update();
        }
        PlanDetail after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Row r = load(id);
        r.status().checkDeletable();
        PlanDetail before = get(id);
        jdbc.sql("""
                        update equipment.care_plan set deleted = true, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("u", CurrentUser.username()).param("id", id).update();
        jdbc.sql("delete from equipment.care_schedule where plan_id = :id").param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, r.code(), Map.of("before", before));
    }

    @Transactional
    void activate(List<Long> ids) {
        List<Row> rows = ids.stream().map(this::load).toList();
        Map<Long, Integer> counts = itemCounts(ids);
        Completeness.Batch batch = Completeness.batch();
        rows.forEach(r -> batch.add(r.code(), completeness(r, counts.getOrDefault(r.id(), 0))));
        batch.orThrow();
        for (Row r : rows) {
            if (r.targetClassId() != null && !targets.isActiveClass(r.targetType(), r.targetClassId())) {
                throw new BusinessException("equipment.plan.targetInactive", r.code());
            }
            setStatus(r, r.status().activate());
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids) {
            Row r = load(id);
            setStatus(r, r.status().deactivate());
        }
    }

    private void setStatus(Row r, DataStatus status) {
        if (status == r.status()) {
            return;
        }
        jdbc.sql("""
                        update equipment.care_plan set status = :s, version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id""")
                .param("s", status.name()).param("u", CurrentUser.username()).param("id", r.id()).update();
        audit.record(ENTITY, r.id(), AuditLog.UPDATE, r.code(),
                Map.of("action", status == DataStatus.ACTIVE ? "activate" : "deactivate"));
    }

    // ---------- 校验 ----------

    private record Normalized(String name, String level, Integer cycleDays, List<PlanItemInput> items,
                              List<OverrideInput> overrides, Map<Long, String> assetCodes) {
    }

    private Normalized normalize(SavePlan in, Row existing) {
        if (in.triggerType() == TriggerType.SHIFT && in.kind() != CareKind.INSPECTION) {
            throw new BusinessException("equipment.plan.shiftOnlyInspection");
        }
        String level = null;
        if (in.kind() == CareKind.MAINTENANCE && StringUtils.hasText(in.level())) {
            level = in.level().strip();
            boolean same = existing != null && level.equals(existing.level());
            if (!same && !dictionaries.isReferenceable(EquipmentDeclarations.MAINTENANCE_LEVEL, level)) {
                throw new BusinessException("equipment.plan.levelInvalid", level);
            }
        }
        Integer cycle = in.triggerType() == TriggerType.CALENDAR ? in.cycleDays() : null;
        Map<Long, String> assetCodes = new HashMap<>();
        if (in.targetClassId() != null) {
            boolean sameClass = existing != null && in.targetClassId().equals(existing.targetClassId());
            TargetClassOption c = targets.findClass(in.targetType(), in.targetClassId())
                    .orElseThrow(() -> BusinessException.notFound("equipment.plan.targetNotFound"));
            if (!sameClass && !targets.isActiveClass(in.targetType(), in.targetClassId())) {
                throw new BusinessException("equipment.plan.targetInactive", c.code());
            }
            targets.assets(in.targetType(), c.id()).forEach(a -> assetCodes.put(a.id(), a.code()));
        }
        List<PlanItemInput> items = in.items() == null ? List.of() : in.items();
        for (PlanItemInput item : items) {
            if (item.valueType() == ValueType.NUMBER && item.lowerLimit() != null && item.upperLimit() != null
                    && item.lowerLimit().compareTo(item.upperLimit()) > 0) {
                throw new BusinessException("equipment.plan.limitInvalid", item.name());
            }
        }
        List<OverrideInput> overrides = in.overrides() == null ? List.of() : in.overrides();
        Set<Long> seen = new HashSet<>();
        for (OverrideInput o : overrides) {
            if (!assetCodes.containsKey(o.assetId())) {
                throw new BusinessException("equipment.plan.overrideAssetInvalid");
            }
            if (!seen.add(o.assetId())) {
                throw new BusinessException("equipment.plan.overrideDuplicated", assetCodes.get(o.assetId()));
            }
        }
        return new Normalized(text(in.name()), level, cycle, items, overrides, assetCodes);
    }

    private void saveChildren(long planId, Normalized n) {
        int line = 0;
        for (PlanItemInput item : n.items()) {
            boolean number = item.valueType() == ValueType.NUMBER;
            jdbc.sql("""
                            insert into equipment.care_plan_item (plan_id, line_no, name, method, standard, value_type,
                                unit, lower_limit, upper_limit)
                            values (:p, :l, :n, :m, :s, :vt, :u, :lo, :up)""")
                    .param("p", planId).param("l", ++line).param("n", item.name().strip())
                    .param("m", text(item.method())).param("s", text(item.standard()))
                    .param("vt", item.valueType().name()).param("u", number ? text(item.unit()) : null)
                    .param("lo", number ? item.lowerLimit() : null).param("up", number ? item.upperLimit() : null)
                    .update();
        }
        for (OverrideInput o : n.overrides()) {
            jdbc.sql("""
                            insert into equipment.care_plan_override (plan_id, asset_id, asset_code, cycle_days, excluded)
                            values (:p, :a, :c, :cy, :ex)""")
                    .param("p", planId).param("a", o.assetId()).param("c", n.assetCodes().get(o.assetId()))
                    .param("cy", o.cycleDays()).param("ex", Boolean.TRUE.equals(o.excluded())).update();
        }
    }

    private void checkCode(String code, Long self) {
        boolean dup = jdbc.sql("""
                        select exists (select 1 from equipment.care_plan where not deleted and upper(code) = upper(:c)
                            and (cast(:self as bigint) is null or id <> :self))""")
                .param("c", code).param("self", self).query(Boolean.class).single();
        if (dup) {
            throw BusinessException.conflict("equipment.plan.codeDuplicated", code);
        }
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    static <T> Map<Long, T> byId(List<T> list, Function<T, Long> id) {
        return list.stream().collect(Collectors.toMap(id, t -> t, (a, b) -> a));
    }

    static List<Long> ids(List<AssetOption> assets) {
        List<Long> r = new ArrayList<>();
        assets.forEach(a -> r.add(a.id()));
        return r;
    }
}
