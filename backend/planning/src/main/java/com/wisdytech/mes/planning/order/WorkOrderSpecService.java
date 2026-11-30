package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.masterdata.ProcessSpecs;
import com.wisdytech.mes.masterdata.ProcessSpecs.Limit;
import com.wisdytech.mes.masterdata.ProcessSpecs.ParamSpec;
import com.wisdytech.mes.masterdata.ProcessSpecs.RecipeSpec;
import com.wisdytech.mes.masterdata.ProcessSpecs.StandardSpec;
import com.wisdytech.mes.planning.WorkOrderSpecs;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 工单工艺快照（2026-11-29，用户定）：下达时从主数据复制工艺标准和配方成 v1（像从主线打分支）；
 * 生产中变更就升版——复制当前版本、改值、新版立即生效、旧版失效。主数据和工单互不影响。
 */
@Service
class WorkOrderSpecService implements WorkOrderSpecs {

    static final String ENTITY = "planning.workOrderSpec";

    private final PlanningQueries q;
    private final ProcessSpecs specs;
    private final AuditLog audit;

    WorkOrderSpecService(PlanningQueries q, ProcessSpecs specs, AuditLog audit) {
        this.q = q;
        this.specs = specs;
        this.audit = audit;
    }

    // ---------- 公开接口 ----------

    @Override
    @Transactional
    public int currentRevision(long workOrderId) {
        Optional<Integer> rev = activeRevision(workOrderId);
        if (rev.isPresent()) {
            return rev.get();
        }
        Optional<Long> material = q.jdbc().sql("select material_id from planning.work_order where id = :wo and not deleted")
                .param("wo", workOrderId).query(Long.class).optional();
        if (material.isEmpty()) {
            return 0;
        }
        createInitial(workOrderId, material.get(), operationsOf(workOrderId), "system");
        return activeRevision(workOrderId).orElse(0);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SpecSnapshot> snapshot(long workOrderId, int revision, long operationId) {
        return q.jdbc().sql("""
                        select id, status, standard_revision, reason, created_by, created_at
                          from planning.work_order_spec_revision where work_order_id = :wo and revision = :rev""")
                .param("wo", workOrderId).param("rev", revision)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getObject(6, OffsetDateTime.class)})
                .optional()
                .map(h -> {
                    List<SpecItem> items = items((Long) h[0], operationId);
                    return new SpecSnapshot(workOrderId, revision, "ACTIVE".equals(h[1]), (String) h[2],
                            (String) h[3], (String) h[4], (OffsetDateTime) h[5],
                            items.stream().filter(it -> it.recipeType() == null).toList(),
                            items.stream().filter(it -> it.recipeType() != null).toList());
                });
    }

    // ---------- 下达时复制 ----------

    /** 下达时（或第一次用到时）从主数据复制 v1；已经有版本时什么也不做 */
    void createInitial(long workOrderId, long materialId, Set<Long> operationIds, String user) {
        if (activeRevision(workOrderId).isPresent()) {
            return;
        }
        Optional<StandardSpec> standard = specs.activeStandard(materialId);
        Long revId = q.jdbc().sql("""
                        insert into planning.work_order_spec_revision (work_order_id, revision, status, standard_id,
                            standard_revision, created_by, created_at)
                        values (:wo, 1, 'ACTIVE', :sid, :srev, :u, now())
                        on conflict do nothing returning id""")
                .param("wo", workOrderId).param("sid", standard.map(StandardSpec::id).orElse(null))
                .param("srev", standard.map(StandardSpec::revision).orElse(null)).param("u", user)
                .query(Long.class).optional().orElse(null);
        if (revId == null) {
            return; // 别的实例刚刚复制过
        }
        int sort = 0;
        for (long op : operationIds) {
            for (ParamSpec p : specs.operationParams(op)) {
                Limit limit = standard.map(st -> st.limits().get(p.id())).orElse(null);
                if (limit != null) {
                    insertItem(revId, op, "LIMIT", null, null, null, null, p.id(), p.code(), p.names(), p.unit(),
                            limit.lower(), limit.target(), limit.upper(), limit.targetText(), sort++);
                }
            }
            for (RecipeSpec r : specs.activeRecipes(materialId, op)) {
                List<ParamSpec> params = specs.operationParams(op);
                for (var s : r.settings()) {
                    long paramId = params.stream().filter(p -> p.code().equals(s.code())).map(ParamSpec::id)
                            .findFirst().orElse(0L);
                    insertItem(revId, op, "SETTING", r.recipeType(), r.revision(), r.equipmentModelCode(),
                            r.equipmentRecipeCode(), paramId, s.code(), s.names(), s.unit(), s.lower(), s.target(),
                            s.upper(), s.targetText(), sort++);
                }
            }
        }
    }

    private Set<Long> operationsOf(long workOrderId) {
        return new LinkedHashSet<>(q.jdbc().sql("""
                        select operation_id from planning.work_order_step where work_order_id = :wo
                         group by operation_id order by min(segment_no), min(seq)""")
                .param("wo", workOrderId).query(Long.class).list());
    }

    // ---------- 查看、升版（工单详情页用） ----------

    List<RevisionView> revisions(long workOrderId) {
        currentRevision(workOrderId);
        return q.jdbc().sql("""
                        select revision, status, standard_revision, reason, created_by, created_at,
                               (select count(*) from planning.work_order_spec_item i where i.revision_id = r.id)
                          from planning.work_order_spec_revision r where work_order_id = :wo order by revision desc""")
                .param("wo", workOrderId)
                .query((rs, i) -> new RevisionView(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getObject(6, OffsetDateTime.class), rs.getInt(7)))
                .list();
    }

    /** 某个版本的全部内容（按工序），工单详情页显示和编辑用 */
    List<OperationSpec> revisionItems(long workOrderId, int revision) {
        Long revId = revisionId(workOrderId, revision)
                .orElseThrow(() -> BusinessException.notFound("planning.workOrderSpec.notFound", revision));
        List<OperationSpec> out = new ArrayList<>();
        Map<Long, String> codes = new java.util.LinkedHashMap<>();
        q.jdbc().sql("select operation_id, operation_code, min(segment_no * 1000 + seq) from planning.work_order_step "
                        + "where work_order_id = :wo group by operation_id, operation_code order by 3")
                .param("wo", workOrderId)
                .query((rs, i) -> codes.put(rs.getLong(1), rs.getString(2))).list();
        for (Map.Entry<Long, String> e : codes.entrySet()) {
            List<SpecItem> items = items(revId, e.getKey());
            if (!items.isEmpty()) {
                out.add(new OperationSpec(String.valueOf(e.getKey()), e.getValue(),
                        items.stream().filter(it -> it.recipeType() == null).toList(),
                        items.stream().filter(it -> it.recipeType() != null).toList()));
            }
        }
        return out;
    }

    /** 升版：复制当前版本、改值，新版立即生效，旧版失效 */
    @Transactional
    RevisionView upgrade(long workOrderId, UpgradeRequest request) {
        if (!StringUtils.hasText(request.reason())) {
            throw new BusinessException("planning.workOrderSpec.reasonRequired");
        }
        if (request.changes() == null || request.changes().isEmpty()) {
            throw new BusinessException("planning.workOrderSpec.noChange");
        }
        String status = q.jdbc().sql("select status from planning.work_order where id = :wo and not deleted for update")
                .param("wo", workOrderId).query(String.class).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.workOrder.notFound", workOrderId));
        if ("COMPLETED".equals(status) || "DRAFT".equals(status)) {
            throw BusinessException.conflict("planning.workOrderSpec.notOpen");
        }
        int current = currentRevision(workOrderId);
        long oldId = revisionId(workOrderId, current).orElseThrow();
        String user = CurrentUser.username();
        q.jdbc().sql("update planning.work_order_spec_revision set status = 'SUPERSEDED' where id = :id")
                .param("id", oldId).update();
        long newId = q.jdbc().sql("""
                        insert into planning.work_order_spec_revision (work_order_id, revision, status, standard_id,
                            standard_revision, reason, created_by, created_at)
                        select work_order_id, revision + 1, 'ACTIVE', standard_id, standard_revision, :reason, :u, now()
                          from planning.work_order_spec_revision where id = :old
                        returning id""")
                .param("old", oldId).param("reason", request.reason().strip()).param("u", user)
                .query(Long.class).single();
        // 复制旧版本的每一项，改了的用新值（按旧项的 ID 对应）
        Map<String, ItemChange> changes = new java.util.HashMap<>();
        request.changes().forEach(c -> changes.put(c.itemId(), c));
        List<Object[]> old = q.jdbc().sql("""
                        select id, operation_id, kind, recipe_type, recipe_revision, equipment_model_code,
                               equipment_recipe_code, param_id, param_code, param_names::text, unit, lower_limit, target,
                               upper_limit, target_text, sort_order
                          from planning.work_order_spec_item where revision_id = :r""")
                .param("r", oldId)
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getLong(8), rs.getString(9),
                        rs.getString(10), rs.getString(11), rs.getBigDecimal(12), rs.getBigDecimal(13),
                        rs.getBigDecimal(14), rs.getString(15), rs.getInt(16)})
                .list();
        List<Map<String, Object>> changed = new ArrayList<>();
        for (Object[] o : old) {
            ItemChange c = changes.remove(String.valueOf(o[0]));
            BigDecimal lower = c == null ? (BigDecimal) o[11] : c.lower();
            BigDecimal target = c == null ? (BigDecimal) o[12] : c.target();
            BigDecimal upper = c == null ? (BigDecimal) o[13] : c.upper();
            String text = c == null ? (String) o[14] : c.targetText();
            if (lower != null && upper != null && lower.compareTo(upper) > 0) {
                throw new BusinessException("planning.workOrderSpec.badRange", o[8]);
            }
            if (c != null) {
                changed.add(Map.of("param", o[8], "before", java.util.Arrays.asList(o[11], o[12], o[13], o[14]),
                        "after", java.util.Arrays.asList(lower, target, upper, text)));
            }
            insertItem(newId, (Long) o[1], (String) o[2], (String) o[3], (String) o[4], (String) o[5], (String) o[6],
                    (Long) o[7], (String) o[8], q.names((String) o[9]), (String) o[10], lower, target, upper, text,
                    (Integer) o[15]);
        }
        if (!changes.isEmpty()) {
            throw new BusinessException("planning.workOrderSpec.itemUnknown");
        }
        audit.record(ENTITY, workOrderId, AuditLog.UPDATE, "v" + (current + 1),
                Map.of("reason", request.reason(), "changes", changed));
        return revisions(workOrderId).get(0);
    }

    // ---------- 读写 ----------

    private Optional<Integer> activeRevision(long workOrderId) {
        return q.jdbc().sql("select revision from planning.work_order_spec_revision where work_order_id = :wo and status = 'ACTIVE'")
                .param("wo", workOrderId).query(Integer.class).optional();
    }

    private Optional<Long> revisionId(long workOrderId, int revision) {
        return q.jdbc().sql("select id from planning.work_order_spec_revision where work_order_id = :wo and revision = :r")
                .param("wo", workOrderId).param("r", revision).query(Long.class).optional();
    }

    private List<SpecItem> items(long revisionId, long operationId) {
        return q.jdbc().sql("""
                        select id, param_id, param_code, param_names::text, unit, lower_limit, target, upper_limit,
                               target_text, recipe_type, recipe_revision, equipment_model_code, equipment_recipe_code
                          from planning.work_order_spec_item where revision_id = :r and operation_id = :op
                         order by sort_order""")
                .param("r", revisionId).param("op", operationId)
                .query((rs, i) -> new SpecItem(String.valueOf(rs.getLong(1)), rs.getLong(2), rs.getString(3),
                        q.names(rs.getString(4)), rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12),
                        rs.getString(13)))
                .list();
    }

    private void insertItem(long revisionId, long operationId, String kind, String recipeType, String recipeRevision,
                            String modelCode, String recipeCode, long paramId, String paramCode,
                            Map<String, String> names, String unit, BigDecimal lower, BigDecimal target,
                            BigDecimal upper, String targetText, int sort) {
        q.jdbc().sql("""
                        insert into planning.work_order_spec_item (revision_id, operation_id, kind, recipe_type,
                            recipe_revision, equipment_model_code, equipment_recipe_code, param_id, param_code,
                            param_names, unit, lower_limit, target, upper_limit, target_text, sort_order)
                        values (:r, :op, :kind, :rt, :rr, :mc, :rc, :pid, :pc, cast(:names as jsonb), :unit, :lo, :tg,
                            :hi, :tt, :sort)""")
                .param("r", revisionId).param("op", operationId).param("kind", kind).param("rt", recipeType)
                .param("rr", recipeRevision).param("mc", modelCode).param("rc", recipeCode).param("pid", paramId)
                .param("pc", paramCode).param("names", q.toJson(names)).param("unit", unit).param("lo", lower)
                .param("tg", target).param("hi", upper).param("tt", targetText).param("sort", sort)
                .update();
    }

    // ---------- 返回结构 ----------

    record RevisionView(int revision, String status, String standardRevision, String reason, String createdBy,
                        OffsetDateTime createdAt, int itemCount) {
    }

    record OperationSpec(String operationId, String operationCode, List<SpecItem> limits, List<SpecItem> settings) {
    }

    /** 升版：原因必填；只改值，不增删项 */
    record UpgradeRequest(String reason, List<ItemChange> changes) {
    }

    record ItemChange(String itemId, BigDecimal lower, BigDecimal target, BigDecimal upper, String targetText) {
    }
}
