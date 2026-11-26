package com.wisdytech.mes.equipment.care;

import com.wisdytech.mes.equipment.care.CareDtos.AssetOption;
import com.wisdytech.mes.equipment.care.CareDtos.CancelRequest;
import com.wisdytech.mes.equipment.care.CareDtos.CareKind;
import com.wisdytech.mes.equipment.care.CareDtos.CareTaskView;
import com.wisdytech.mes.equipment.care.CareDtos.ConfirmRequest;
import com.wisdytech.mes.equipment.care.CareDtos.ExecuteLine;
import com.wisdytech.mes.equipment.care.CareDtos.ExecuteRequest;
import com.wisdytech.mes.equipment.care.CareDtos.GenerateResult;
import com.wisdytech.mes.equipment.care.CareDtos.Judgement;
import com.wisdytech.mes.equipment.care.CareDtos.PlanItemView;
import com.wisdytech.mes.equipment.care.CareDtos.RepairRequest;
import com.wisdytech.mes.equipment.care.CareDtos.TaskDetail;
import com.wisdytech.mes.equipment.care.CareDtos.TaskLineView;
import com.wisdytech.mes.equipment.care.CareDtos.TaskPlanView;
import com.wisdytech.mes.equipment.care.CareDtos.TaskSearch;
import com.wisdytech.mes.equipment.care.CareDtos.TaskStatus;
import com.wisdytech.mes.equipment.care.CareDtos.TriggerType;
import com.wisdytech.mes.equipment.care.CareDtos.ValueType;
import com.wisdytech.mes.equipment.history.AssetEvents;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.equipment.history.AssetEvents.EventType;
import com.wisdytech.mes.equipment.history.EquipmentDeclarations;
import com.wisdytech.mes.equipment.repair.RepairService;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import com.wisdytech.mes.masterdata.ShiftCatalog.ShiftAt;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.SystemConfig;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 检查任务的业务规则（2026-11-26 决策）：
 * <ul>
 *   <li>任务由系统生成（每 10 分钟一次，也可以手动"立即生成"）：每个班次的点检在当班生成；按日历的计划在到期日前
 *       "合并窗口"天数内生成；</li>
 *   <li>合并：同一台设备、同一类（点检 / 保养 / 校验）还没执行的任务，到期日相差不超过合并窗口（默认 7 天，系统配置）
 *       就合成一个任务，项目放在一起，只停机一次；一个计划在一台设备上同时只有一个没完成的任务；</li>
 *   <li>执行：每个项目都要填；数值项按上下限自动判定；有一项不合格整个任务不合格，可以同时报修；</li>
 *   <li>合并的计划里有一个"要确认"，任务执行后就进入待确认；确认不通过退回重做；</li>
 *   <li>完成后，按日历的计划从完成日顺延一个周期（单台设备的例外周期优先）；取消（跳过本次）从这次的到期日顺延；</li>
 *   <li>状态变化都按"当前状态 + 版本号"更新，两个人同时操作只有一个成功。</li>
 * </ul>
 */
@Service
class CareTaskService {

    static final String ENTITY = "equipment.careTask";
    private static final String COLUMNS = """
            t.id, t.code, t.kind, t.asset_type, t.asset_id, t.asset_code, t.asset_name, t.due_date, t.production_date,
            t.shift_code, t.status, t.result, t.remark, t.executed_by, t.executed_at, t.confirmed_by, t.confirmed_at,
            t.confirm_remark, t.cancel_reason, t.repair_order_id, r.code, t.version, t.created_at,
            (select string_agg(coalesce(p.plan_name, p.plan_code), '、' order by p.plan_code)
             from equipment.care_task_plan p where p.task_id = t.id)""";
    private static final String FROM = " " + " " + """
             from equipment.care_task t left join equipment.repair_order r on r.id = t.repair_order_id""";

    private final JdbcClient jdbc;
    private final CarePlanService plans;
    private final CareTargets targets;
    private final ShiftCatalog shifts;
    private final RepairService repairs;
    private final CodeGenerator codes;
    private final Dictionaries dictionaries;
    private final SystemConfig config;
    private final AssetEvents events;
    private final AuditLog audit;

    CareTaskService(JdbcClient jdbc, CarePlanService plans, CareTargets targets, ShiftCatalog shifts,
                    RepairService repairs, CodeGenerator codes, Dictionaries dictionaries, SystemConfig config,
                    AssetEvents events, AuditLog audit) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.targets = targets;
        this.shifts = shifts;
        this.repairs = repairs;
        this.codes = codes;
        this.dictionaries = dictionaries;
        this.config = config;
        this.events = events;
        this.audit = audit;
    }

    private record Row(long id, String code, CareKind kind, AssetType assetType, long assetId, String assetCode,
                       String assetName, LocalDate dueDate, LocalDate productionDate, String shiftCode,
                       TaskStatus status, Judgement result, String remark, String executedBy,
                       OffsetDateTime executedAt, String confirmedBy, OffsetDateTime confirmedAt, String confirmRemark,
                       String cancelReason, Long repairOrderId, String repairOrderCode, int version,
                       OffsetDateTime createdAt, String planNames) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), CareKind.valueOf(rs.getString(3)),
                AssetType.valueOf(rs.getString(4)), rs.getLong(5), rs.getString(6), rs.getString(7),
                rs.getObject(8, LocalDate.class), rs.getObject(9, LocalDate.class), rs.getString(10),
                TaskStatus.valueOf(rs.getString(11)), rs.getString(12) == null ? null : Judgement.valueOf(rs.getString(12)),
                rs.getString(13), rs.getString(14), rs.getObject(15, OffsetDateTime.class), rs.getString(16),
                rs.getObject(17, OffsetDateTime.class), rs.getString(18), rs.getString(19), (Long) rs.getObject(20),
                rs.getString(21), rs.getInt(22), rs.getObject(23, OffsetDateTime.class), rs.getString(24));
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.systemDefault());
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<CareTaskView> search(TaskSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        Map<String, Object> params = new HashMap<>();
        params.put("kind", s.kind() == null ? null : s.kind().name());
        params.put("st", s.status() == null ? null : s.status().name());
        params.put("t", s.assetType() == null ? null : s.assetType().name());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        params.put("overdue", Boolean.TRUE.equals(s.overdue()));
        params.put("today", today());
        params.put("df", s.dueFrom());
        params.put("dt", s.dueTo());
        String where = " " + " " + """
                 where (cast(:kind as text) is null or t.kind = :kind)
                   and (cast(:st as text) is null or t.status = :st)
                   and (cast(:t as text) is null or t.asset_type = :t)
                   and (cast(:k as text) is null or upper(t.code) like :k or upper(t.asset_code) like :k
                        or upper(coalesce(t.asset_name, '')) like :k)
                   and (not :overdue or (t.status = 'OPEN' and t.due_date < :today))
                   and (cast(:df as date) is null or t.due_date >= :df)
                   and (cast(:dt as date) is null or t.due_date <= :dt)""";
        long total = jdbc.sql("select count(*)" + FROM + where).params(params).query(Long.class).single();
        List<CareTaskView> items = jdbc.sql("select " + COLUMNS + FROM + where + " " + """
                         order by case t.status when 'OPEN' then 0 when 'PENDING_CONFIRM' then 1 else 2 end,
                            t.due_date, t.code limit :size offset :offset""")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(CareTaskService::row).list().stream().map(this::view).toList();
        return new PageResult<>(items, total, page, size);
    }

    @Transactional(readOnly = true)
    TaskDetail get(long id) {
        Row r = load(id);
        List<TaskPlanView> taskPlans = jdbc.sql("""
                        select tp.plan_id, tp.plan_code, tp.plan_name, tp.level, tp.due_date,
                            coalesce(p.require_confirm, false)
                        from equipment.care_task_plan tp left join equipment.care_plan p on p.id = tp.plan_id
                        where tp.task_id = :id order by tp.due_date, tp.plan_code""")
                .param("id", id)
                .query((rs, i) -> new TaskPlanView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(4) == null ? null
                                : dictionaries.label(EquipmentDeclarations.MAINTENANCE_LEVEL, rs.getString(4)),
                        rs.getObject(5, LocalDate.class), rs.getBoolean(6)))
                .list();
        return new TaskDetail(view(r), taskPlans, lines(id));
    }

    private List<TaskLineView> lines(long taskId) {
        return jdbc.sql("""
                        select id, plan_id, line_no, name, method, standard, value_type, unit, lower_limit, upper_limit,
                            value_number, value_check, judgement, remark
                        from equipment.care_task_line where task_id = :id order by line_no""")
                .param("id", taskId)
                .query((rs, i) -> new TaskLineView(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), ValueType.valueOf(rs.getString(7)), rs.getString(8),
                        rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), (Boolean) rs.getObject(12),
                        rs.getString(13) == null ? null : Judgement.valueOf(rs.getString(13)), rs.getString(14)))
                .list();
    }

    private CareTaskView view(Row r) {
        boolean overdue = r.status() == TaskStatus.OPEN && r.dueDate().isBefore(today());
        return new CareTaskView(r.id(), r.code(), r.kind(), r.assetType(), r.assetId(), r.assetCode(), r.assetName(),
                r.dueDate(), r.productionDate(), r.shiftCode(), r.status(), overdue, r.result(), r.planNames(),
                r.remark(), r.executedBy(), r.executedAt(), r.confirmedBy(), r.confirmedAt(), r.confirmRemark(),
                r.cancelReason(), r.repairOrderId(), r.repairOrderCode(), r.version(), r.createdAt());
    }

    private Row load(long id) {
        return jdbc.sql("select " + COLUMNS + FROM + " where t.id = :id").param("id", id)
                .query(CareTaskService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.task.notFound"));
    }

    // ---------- 生成 ----------

    private record Override(Integer cycleDays, boolean excluded) {
    }

    /** 生成到期的任务（定时任务和"立即生成"共用；同一时间只有一个在跑） */
    @Transactional
    GenerateResult generate() {
        jdbc.sql("select pg_advisory_xact_lock(hashtext('equipment.careGenerate'))").query((rs, i) -> 1).list();
        int window = config.integer(EquipmentDeclarations.MERGE_WINDOW_DAYS);
        LocalDate today = today();
        int[] counts = new int[2];
        List<CarePlanService.Row> active = jdbc.sql("select " + CarePlanService.columns() + " " + """
                         from equipment.care_plan where not deleted and status = 'ACTIVE'
                            and target_class_id is not null order by code""")
                .query(CarePlanService::row).list();
        ShiftAt shiftAt = null;
        for (CarePlanService.Row plan : active) {
            List<PlanItemView> items = plans.items(plan.id());
            if (items.isEmpty()) {
                continue;
            }
            Map<Long, Override> overrides = new HashMap<>();
            jdbc.sql("select asset_id, cycle_days, excluded from equipment.care_plan_override where plan_id = :p")
                    .param("p", plan.id())
                    .query((rs, i) -> overrides.put(rs.getLong(1),
                            new Override((Integer) rs.getObject(2), rs.getBoolean(3))))
                    .list();
            List<AssetOption> assets = targets.assets(plan.targetType(), plan.targetClassId()).stream()
                    .filter(a -> !overrides.containsKey(a.id()) || !overrides.get(a.id()).excluded()).toList();
            if (plan.triggerType() == TriggerType.SHIFT) {
                if (shiftAt == null) {
                    shiftAt = ShiftCatalog.locate(shifts.enabled(), LocalDateTime.now(ZoneId.systemDefault()));
                }
                if (shiftAt.shift() == null) {
                    continue;
                }
                for (AssetOption a : assets) {
                    generateShift(plan, items, a, shiftAt, counts);
                }
            } else {
                for (AssetOption a : assets) {
                    generateCalendar(plan, items, a, today, window, counts);
                }
            }
        }
        return new GenerateResult(counts[0], counts[1]);
    }

    private void generateShift(CarePlanService.Row plan, List<PlanItemView> items, AssetOption a, ShiftAt at,
                               int[] counts) {
        record Existing(long id, String status) {
        }
        Existing task = jdbc.sql("""
                        select id, status from equipment.care_task
                        where kind = :k and asset_type = :t and asset_id = :a and production_date = :d and shift_id = :s
                          and status <> 'CANCELLED'""")
                .param("k", plan.kind().name()).param("t", plan.targetType().name()).param("a", a.id())
                .param("d", at.productionDate()).param("s", at.shift().id())
                .query((rs, i) -> new Existing(rs.getLong(1), rs.getString(2))).optional().orElse(null);
        if (task == null) {
            long id = createTask(plan, a, at.productionDate(), at);
            attach(id, plan, items, at.productionDate());
            counts[0]++;
        } else if ("OPEN".equals(task.status()) && !hasPlan(task.id(), plan.id())) {
            attach(task.id(), plan, items, at.productionDate());
            counts[1]++;
        }
    }

    private void generateCalendar(CarePlanService.Row plan, List<PlanItemView> items, AssetOption a, LocalDate today,
                                  int window, int[] counts) {
        LocalDate first = plan.startDate() == null ? today : plan.startDate();
        jdbc.sql("""
                        insert into equipment.care_schedule (plan_id, asset_id, next_due) values (:p, :a, :d)
                        on conflict (plan_id, asset_id) do nothing""")
                .param("p", plan.id()).param("a", a.id()).param("d", first).update();
        LocalDate due = jdbc.sql("select next_due from equipment.care_schedule where plan_id = :p and asset_id = :a")
                .param("p", plan.id()).param("a", a.id()).query(LocalDate.class).single();
        if (due.isAfter(today.plusDays(window))) {
            return;
        }
        boolean pending = jdbc.sql("""
                        select exists (select 1 from equipment.care_task_plan tp
                            join equipment.care_task t on t.id = tp.task_id
                            where tp.plan_id = :p and t.asset_type = :t and t.asset_id = :a
                              and t.status in ('OPEN', 'PENDING_CONFIRM'))""")
                .param("p", plan.id()).param("t", plan.targetType().name()).param("a", a.id())
                .query(Boolean.class).single();
        if (pending) {
            return;
        }
        Long candidate = jdbc.sql("""
                        select id from equipment.care_task
                        where kind = :k and asset_type = :t and asset_id = :a and status = 'OPEN' and shift_id is null
                          and due_date between :from and :to
                        order by abs(due_date - cast(:d as date)), due_date limit 1""")
                .param("k", plan.kind().name()).param("t", plan.targetType().name()).param("a", a.id())
                .param("from", due.minusDays(window)).param("to", due.plusDays(window)).param("d", due)
                .query(Long.class).optional().orElse(null);
        if (candidate == null) {
            long id = createTask(plan, a, due, null);
            attach(id, plan, items, due);
            counts[0]++;
        } else {
            attach(candidate, plan, items, due);
            jdbc.sql("""
                            update equipment.care_task set due_date = least(due_date, :d), version = version + 1,
                                updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("d", due).param("u", CurrentUser.username()).param("id", candidate).update();
            counts[1]++;
        }
    }

    private boolean hasPlan(long taskId, long planId) {
        return jdbc.sql("select exists (select 1 from equipment.care_task_plan where task_id = :t and plan_id = :p)")
                .param("t", taskId).param("p", planId).query(Boolean.class).single();
    }

    private long createTask(CarePlanService.Row plan, AssetOption a, LocalDate due, ShiftAt at) {
        String code = codes.next(EquipmentDeclarations.CARE_TASK_NO);
        String user = CurrentUser.username();
        return jdbc.sql("""
                        insert into equipment.care_task (code, kind, asset_type, asset_id, asset_code, asset_name, due_date,
                            production_date, shift_id, shift_code, status, created_by, created_at, updated_by, updated_at)
                        values (:c, :k, :t, :a, :ac, :an, :d, :pd, :s, :sc, 'OPEN', :u, now(), :u, now())
                        returning id""")
                .param("c", code).param("k", plan.kind().name()).param("t", plan.targetType().name())
                .param("a", a.id()).param("ac", a.code()).param("an", a.name()).param("d", due)
                .param("pd", at == null ? null : at.productionDate())
                .param("s", at == null ? null : at.shift().id()).param("sc", at == null ? null : at.shift().code())
                .param("u", user).query(Long.class).single();
    }

    /** 把计划和它的项目加进任务（项目复制一份） */
    private void attach(long taskId, CarePlanService.Row plan, List<PlanItemView> items, LocalDate due) {
        jdbc.sql("""
                        insert into equipment.care_task_plan (task_id, plan_id, plan_code, plan_name, level, due_date)
                        values (:t, :p, :pc, :pn, :l, :d)""")
                .param("t", taskId).param("p", plan.id()).param("pc", plan.code()).param("pn", plan.name())
                .param("l", plan.level()).param("d", due).update();
        int line = jdbc.sql("select coalesce(max(line_no), 0) from equipment.care_task_line where task_id = :t")
                .param("t", taskId).query(Integer.class).single();
        for (PlanItemView item : items) {
            jdbc.sql("""
                            insert into equipment.care_task_line (task_id, plan_id, line_no, name, method, standard,
                                value_type, unit, lower_limit, upper_limit)
                            values (:t, :p, :l, :n, :m, :s, :vt, :u, :lo, :up)""")
                    .param("t", taskId).param("p", plan.id()).param("l", ++line).param("n", item.name())
                    .param("m", item.method()).param("s", item.standard()).param("vt", item.valueType().name())
                    .param("u", item.unit()).param("lo", item.lowerLimit()).param("up", item.upperLimit()).update();
        }
    }

    // ---------- 执行、确认、取消 ----------

    @Transactional
    TaskDetail execute(long id, ExecuteRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        if (r.status() != TaskStatus.OPEN) {
            throw BusinessException.conflict("equipment.task.notOpen", r.code());
        }
        Map<Long, ExecuteLine> inputs = in.lines().stream()
                .collect(Collectors.toMap(ExecuteLine::lineId, l -> l, (x, y) -> y));
        List<String> failed = new ArrayList<>();
        for (TaskLineView line : lines(id)) {
            ExecuteLine e = inputs.get(line.id());
            Judgement j = judge(line, e);
            if (j == Judgement.FAIL) {
                failed.add(line.name());
            }
            jdbc.sql("""
                            update equipment.care_task_line set value_number = :n, value_check = :c, judgement = :j,
                                remark = :r
                            where id = :id""")
                    .param("n", line.valueType() == ValueType.NUMBER ? e.valueNumber() : null)
                    .param("c", line.valueType() == ValueType.CHECK ? e.valueCheck() : null).param("j", j.name())
                    .param("r", text(e.remark())).param("id", line.id()).update();
        }
        Judgement result = failed.isEmpty() ? Judgement.PASS : Judgement.FAIL;
        boolean confirm = jdbc.sql("""
                        select exists (select 1 from equipment.care_task_plan tp
                            join equipment.care_plan p on p.id = tp.plan_id
                            where tp.task_id = :id and p.require_confirm)""")
                .param("id", id).query(Boolean.class).single();
        TaskStatus next = confirm ? TaskStatus.PENDING_CONFIRM : TaskStatus.DONE;
        String user = CurrentUser.username();
        int updated = jdbc.sql("""
                        update equipment.care_task set status = :s, result = :res, remark = :rm, executed_by = :u,
                            executed_at = now(), confirm_remark = null, version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id and status = 'OPEN' and version = :v""")
                .param("s", next.name()).param("res", result.name()).param("rm", text(in.remark())).param("u", user)
                .param("id", id).param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        if (next == TaskStatus.DONE) {
            complete(load(id));
        }
        if (result == Judgement.FAIL && Boolean.TRUE.equals(in.reportRepair())) {
            report(load(id), in.repairTitle(), failed);
        }
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(),
                Map.of("action", "execute", "result", result.name(), "status", next.name()));
        return get(id);
    }

    private Judgement judge(TaskLineView line, ExecuteLine e) {
        if (line.valueType() == ValueType.CHECK) {
            if (e == null || e.valueCheck() == null) {
                throw new BusinessException("equipment.task.lineMissing", line.name());
            }
            return e.valueCheck() ? Judgement.PASS : Judgement.FAIL;
        }
        if (e == null || e.valueNumber() == null) {
            throw new BusinessException("equipment.task.lineMissing", line.name());
        }
        BigDecimal v = e.valueNumber();
        boolean ok = (line.lowerLimit() == null || v.compareTo(line.lowerLimit()) >= 0)
                && (line.upperLimit() == null || v.compareTo(line.upperLimit()) <= 0);
        return ok ? Judgement.PASS : Judgement.FAIL;
    }

    @Transactional
    TaskDetail confirm(long id, ConfirmRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        if (r.status() != TaskStatus.PENDING_CONFIRM) {
            throw BusinessException.conflict("equipment.task.notPendingConfirm", r.code());
        }
        boolean approved = Boolean.TRUE.equals(in.approved());
        if (!approved && text(in.note()) == null) {
            throw new BusinessException("equipment.task.rejectReasonRequired");
        }
        TaskStatus next = approved ? TaskStatus.DONE : TaskStatus.OPEN;
        int updated = jdbc.sql("""
                        update equipment.care_task set status = :s, confirmed_by = :cb, confirmed_at = :ca,
                            confirm_remark = :n, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and status = 'PENDING_CONFIRM' and version = :v""")
                .param("s", next.name()).param("cb", approved ? CurrentUser.username() : null)
                .param("ca", approved ? OffsetDateTime.now() : null).param("n", text(in.note()))
                .param("u", CurrentUser.username()).param("id", id).param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        if (approved) {
            complete(load(id));
        }
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("action", approved ? "confirm" : "reject"));
        return get(id);
    }

    /** 取消（跳过本次）：按日历的计划从这次的到期日顺延一个周期 */
    @Transactional
    TaskDetail cancel(long id, CancelRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        if (r.status() != TaskStatus.OPEN) {
            throw BusinessException.conflict("equipment.task.notOpen", r.code());
        }
        int updated = jdbc.sql("""
                        update equipment.care_task set status = 'CANCELLED', cancel_reason = :reason,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and status = 'OPEN' and version = :v""")
                .param("reason", in.reason().strip()).param("u", CurrentUser.username()).param("id", id)
                .param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        reschedule(r, null);
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("action", "cancel", "reason", in.reason().strip()));
        return get(id);
    }

    /** 已执行、不合格、还没报修的任务转报修 */
    @Transactional
    TaskDetail repair(long id, RepairRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        if (r.result() != Judgement.FAIL || r.status() == TaskStatus.OPEN || r.status() == TaskStatus.CANCELLED) {
            throw BusinessException.conflict("equipment.task.notFailed", r.code());
        }
        if (r.repairOrderId() != null) {
            throw BusinessException.conflict("equipment.task.alreadyReported", r.code());
        }
        List<String> failed = lines(id).stream().filter(l -> l.judgement() == Judgement.FAIL)
                .map(TaskLineView::name).toList();
        report(r, in.title(), failed);
        jdbc.sql("update equipment.care_task set version = version + 1, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        return get(id);
    }

    private void report(Row r, String title, List<String> failed) {
        String t = StringUtils.hasText(title) ? title.strip() : r.code() + " " + String.join("、", failed);
        boolean stopped = jdbc.sql("""
                        select exists (select 1 from equipment.care_task_plan tp
                            join equipment.care_plan p on p.id = tp.plan_id where tp.task_id = :id and p.stop_required)""")
                .param("id", r.id()).query(Boolean.class).single();
        long orderId = repairs.reportForCareTask(r.assetType(), r.assetId(), r.id(), t,
                String.join("、", failed), stopped);
        jdbc.sql("update equipment.care_task set repair_order_id = :o where id = :id")
                .param("o", orderId).param("id", r.id()).update();
    }

    /** 任务完成：按日历的计划从完成日顺延；写资产履历 */
    private void complete(Row r) {
        reschedule(r, r.executedAt());
        EventType type = switch (r.kind()) {
            case INSPECTION -> EventType.INSPECTION_DONE;
            case MAINTENANCE -> EventType.MAINTENANCE_DONE;
            case CALIBRATION -> EventType.CALIBRATION_DONE;
        };
        events.record(r.assetType(), r.assetId(), r.assetCode(), type, "CARE_TASK", r.id(), r.code(),
                r.planNames() + "：" + r.result());
    }

    /**
     * 顺延按日历的计划：完成时 doneAt 不为空，从完成日算；取消时为空，从这次的到期日算。
     */
    private void reschedule(Row r, OffsetDateTime doneAt) {
        record TaskPlan(long planId, LocalDate due, Integer cycle, String trigger) {
        }
        List<TaskPlan> taskPlans = jdbc.sql("""
                        select tp.plan_id, tp.due_date, coalesce(o.cycle_days, p.cycle_days), p.trigger_type
                        from equipment.care_task_plan tp
                        join equipment.care_plan p on p.id = tp.plan_id
                        left join equipment.care_plan_override o on o.plan_id = tp.plan_id and o.asset_id = :a
                        where tp.task_id = :id""")
                .param("a", r.assetId()).param("id", r.id())
                .query((rs, i) -> new TaskPlan(rs.getLong(1), rs.getObject(2, LocalDate.class),
                        (Integer) rs.getObject(3), rs.getString(4)))
                .list();
        for (TaskPlan tp : taskPlans) {
            if (!"CALENDAR".equals(tp.trigger()) || tp.cycle() == null) {
                continue;
            }
            LocalDate base = doneAt == null ? tp.due() : doneAt.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
            jdbc.sql("""
                            insert into equipment.care_schedule (plan_id, asset_id, last_done_at, next_due)
                            values (:p, :a, :done, :next)
                            on conflict (plan_id, asset_id) do update set next_due = excluded.next_due,
                                last_done_at = coalesce(excluded.last_done_at, equipment.care_schedule.last_done_at)""")
                    .param("p", tp.planId()).param("a", r.assetId()).param("done", doneAt)
                    .param("next", base.plusDays(tp.cycle())).update();
        }
    }

    private static void checkVersion(Row r, Integer version) {
        if (version == null || version != r.version()) {
            throw BusinessException.staleVersion();
        }
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
