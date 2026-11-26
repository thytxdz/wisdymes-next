package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.SystemConfig;
import com.wisdytech.mes.planning.BatchClosed;
import com.wisdytech.mes.planning.ProductionActivity;
import com.wisdytech.mes.planning.order.OrderDtos.BatchDetail;
import com.wisdytech.mes.planning.order.OrderDtos.BatchInput;
import com.wisdytech.mes.planning.order.OrderDtos.BatchMode;
import com.wisdytech.mes.planning.order.OrderDtos.BatchSearch;
import com.wisdytech.mes.planning.order.OrderDtos.BatchStatus;
import com.wisdytech.mes.planning.order.OrderDtos.BatchView;
import com.wisdytech.mes.planning.order.OrderDtos.MaterialChangeInput;
import com.wisdytech.mes.planning.order.OrderDtos.MaterialOption;
import com.wisdytech.mes.planning.order.OrderDtos.OrderStatus;
import com.wisdytech.mes.planning.order.OrderDtos.SplitInput;
import com.wisdytech.mes.planning.order.OrderDtos.SplitOption;
import com.wisdytech.mes.planning.order.OrderDtos.StepPlanView;
import com.wisdytech.mes.planning.order.PlanningQueries.BatchRow;
import com.wisdytech.mes.planning.order.PlanningQueries.OrderRow;
import com.wisdytech.mes.planning.order.PlanningQueries.WorkOrderRow;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生产批次的业务规则（2026-11-24 决策）：
 * <ul>
 *   <li>批次挂在订单下、跨工段（同一批次号从正负极贯穿到化成）；不属于订单的工单，批次只对应这一个工单；</li>
 *   <li>整单一批：订单下达时自动建一个已下达的批次，不能再手动加（可以裂变）；手动分批：生产自己切批次；</li>
 *   <li>批次计划数量合计（不含裂变批次）不能超过订单数量 ×（1 + 系统配置的允许超出比例）；</li>
 *   <li>草稿 → 已下达（可以被设备激活）→ 生产中 ⇄ 暂停 → 已完工；只有草稿能改数量、能删除；</li>
 *   <li>完工人工确认、不能强制：有在制品或没报工报料的产出就不能完工（由生产执行通过 ProductionActivity 告诉计划）；</li>
 *   <li>裂变：从父批次分出子批次，带起始工序和偏差记录，子批次只在起始工序所在的工单和它上面各层有计划。</li>
 * </ul>
 */
@Service
class BatchService {

    static final String ENTITY = "planning.batch";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PlanningQueries q;
    private final JdbcClient jdbc;
    private final ReleaseEngine engine;
    private final AuditLog audit;
    private final CodeGenerator codes;
    private final SystemConfig config;
    private final ApplicationEventPublisher events;

    BatchService(PlanningQueries q, ReleaseEngine engine, AuditLog audit, CodeGenerator codes, SystemConfig config,
                 ApplicationEventPublisher events) {
        this.q = q;
        this.events = events;
        this.jdbc = q.jdbc();
        this.engine = engine;
        this.audit = audit;
        this.codes = codes;
        this.config = config;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<BatchView> search(BatchSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where not b.deleted");
        Map<String, Object> params = new HashMap<>();
        if (StringUtils.hasText(s.keyword())) {
            where.append(" and lower(b.code) like :kw");
            params.put("kw", "%" + s.keyword().strip().toLowerCase() + "%");
        }
        if (s.statuses() != null && !s.statuses().isEmpty()) {
            where.append(" and b.status in (:statuses)");
            params.put("statuses", s.statuses().stream().map(Enum::name).toList());
        }
        if (s.orderId() != null) {
            where.append(" and b.order_id = :order");
            params.put("order", s.orderId());
        }
        if (s.workOrderId() != null) {
            where.append(" and exists (select 1 from planning.batch_work_order bw where bw.batch_id = b.id"
                    + " and bw.work_order_id = :wo)");
            params.put("wo", s.workOrderId());
        }
        long total = jdbc.sql("select count(*) from planning.batch b" + where).params(params)
                .query(Long.class).single();
        List<BatchRow> rows = jdbc.sql("select " + PlanningQueries.BATCH_COLUMNS + " from planning.batch b" + where
                        + " order by b.created_at desc, b.id desc limit :limit offset :offset")
                .params(params).param("limit", size).param("offset", (page - 1) * size)
                .query(PlanningQueries::batchRow).list();
        return new PageResult<>(q.batchViews(rows), total, page, size);
    }

    @Transactional(readOnly = true)
    BatchDetail get(long id) {
        BatchRow b = q.batch(id);
        List<StepPlanView> plans = jdbc.sql("""
                        select p.work_order_id, w.code, p.step_id, s.segment_no, s.seq, s.operation_id,
                               s.operation_code, s.operation_names::text, p.target_quantity, p.unit
                        from planning.batch_step_plan p
                        join planning.work_order w on w.id = p.work_order_id
                        join planning.work_order_step s on s.id = p.step_id
                        where p.batch_id = :id order by w.seq, s.segment_no, s.seq""")
                .param("id", id)
                .query((rs, i) -> new StepPlanView(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4),
                        rs.getInt(5), rs.getLong(6), rs.getString(7), q.names(rs.getString(8)), rs.getBigDecimal(9),
                        rs.getString(10)))
                .list();
        List<BatchRow> children = jdbc.sql("select " + PlanningQueries.BATCH_COLUMNS
                        + " from planning.batch b where b.parent_id = :id and not b.deleted order by b.code")
                .param("id", id).query(PlanningQueries::batchRow).list();
        return new BatchDetail(q.batchViews(List.of(b)).getFirst(), plans, q.batchViews(children));
    }

    private BatchView view(long id) {
        return q.batchViews(List.of(q.batch(id))).getFirst();
    }

    // ---------- 归属：订单，或不属于订单的工单 ----------

    /** 批次属于谁：订单（跨工段），或者一个不属于订单的工单 */
    private record Owner(Long orderId, Long workOrderId, String code, BigDecimal quantity, OrderStatus status,
                         BatchMode batchMode) {
    }

    private Owner owner(Long orderId, Long workOrderId, boolean lock) {
        if (orderId != null) {
            OrderRow o = lock ? q.lockOrder(orderId) : q.order(orderId);
            return new Owner(o.id(), null, o.code(), o.quantity(), o.status(), o.batchMode());
        }
        if (workOrderId == null) {
            throw new BusinessException("planning.batch.ownerRequired");
        }
        WorkOrderRow w = lock ? q.lockWorkOrder(workOrderId) : q.workOrder(workOrderId);
        if (w.orderId() != null) {
            // 属于订单的工单：批次挂在订单上
            return owner(w.orderId(), null, lock);
        }
        return new Owner(null, w.id(), w.code(), w.quantity(), w.status(), w.batchMode());
    }

    private Owner ownerOf(BatchRow b, boolean lock) {
        if (b.orderId() != null) {
            return owner(b.orderId(), null, lock);
        }
        long wo = q.standaloneWorkOrderOf(b.id())
                .orElseThrow(() -> BusinessException.notFound("planning.workOrder.notFound", String.valueOf(b.id())));
        return owner(null, wo, lock);
    }

    private static void requireOpen(Owner owner) {
        if (owner.status() != OrderStatus.RELEASED && owner.status() != OrderStatus.IN_PROGRESS) {
            throw BusinessException.conflict("planning.batch.ownerNotOpen", owner.code());
        }
    }

    // ---------- 新建、修改、删除 ----------

    /** 订单（或不属于订单的工单）下达、整单一批时自动建的批次：直接是已下达 */
    long createReleased(Long orderId, Long workOrderId, BigDecimal quantity, LocalDate start, LocalDate end,
                        String user) {
        String code = codes.next(PlanningDeclarations.BATCH_NO);
        checkCodeFree(code, null);
        long id = insert(code, orderId, null, null, quantity, start, end, BatchStatus.RELEASED, null, null, null, user);
        if (orderId == null) {
            linkStandalone(id, workOrderId, quantity);
        }
        engine.replan(orderId, workOrderId);
        return id;
    }

    @Transactional
    BatchView create(BatchInput input) {
        Owner owner = owner(input.orderId(), input.workOrderId(), true);
        requireOpen(owner);
        if (owner.batchMode() == BatchMode.SINGLE) {
            throw BusinessException.conflict("planning.batch.singleMode", owner.code());
        }
        checkDates(input.planStart(), input.planEnd());
        checkTotal(owner, input.quantity(), null);
        String code = StringUtils.hasText(input.code()) ? input.code().strip() : codes.next(PlanningDeclarations.BATCH_NO);
        checkCodeFree(code, null);
        String user = CurrentUser.username();
        long id = insert(code, owner.orderId(), null, null, input.quantity(), input.planStart(), input.planEnd(),
                BatchStatus.DRAFT, null, null, blank(input.remark()), user);
        if (owner.orderId() == null) {
            linkStandalone(id, owner.workOrderId(), input.quantity());
        }
        engine.replan(owner.orderId(), owner.workOrderId());
        BatchView after = view(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", after));
        return after;
    }

    /** 草稿可以改编号、数量、日期和备注；已下达以后只能改日期和备注 */
    @Transactional
    BatchView update(long id, BatchInput input) {
        BatchRow before = q.lockBatch(id);
        OrderService.checkVersion(before.version(), input.version());
        Owner owner = ownerOf(before, true);
        checkDates(input.planStart(), input.planEnd());
        if (before.status() == BatchStatus.COMPLETED) {
            throw BusinessException.conflict("planning.batch.completed", before.code());
        }
        String code = before.code();
        BigDecimal quantity = before.quantity();
        if (before.status() == BatchStatus.DRAFT) {
            code = StringUtils.hasText(input.code()) ? input.code().strip() : before.code();
            checkCodeFree(code, id);
            quantity = input.quantity();
            if (before.parentId() == null) {
                checkTotal(owner, quantity, id);
            } else {
                checkSplitQuantity(q.batch(before.parentId()), quantity, id);
            }
        } else if (input.quantity().compareTo(before.quantity()) != 0
                || (StringUtils.hasText(input.code()) && !input.code().strip().equals(before.code()))) {
            throw BusinessException.conflict("planning.batch.releasedFieldsLocked", before.code());
        }
        jdbc.sql("""
                        update planning.batch set code = :code, quantity = :qty, plan_start = :start, plan_end = :end,
                            remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("code", code).param("qty", quantity).param("start", input.planStart())
                .param("end", input.planEnd()).param("remark", blank(input.remark()))
                .param("u", CurrentUser.username()).param("id", id).update();
        engine.replan(owner.orderId(), owner.workOrderId());
        BatchView after = view(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        BatchRow before = q.lockBatch(id);
        Owner owner = ownerOf(before, true);
        if (before.status() != BatchStatus.DRAFT) {
            throw BusinessException.conflict("planning.batch.notDraft", before.code());
        }
        if (hasChildren(id)) {
            throw BusinessException.conflict("planning.batch.hasChildren", before.code());
        }
        deleteAll(List.of(id), BatchClosed.Reason.DELETED);
        engine.replan(owner.orderId(), owner.workOrderId());
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    /** 删掉批次和它的计划（撤回订单、删除草稿批次时用）；同时发出 {@link BatchClosed}，生产管理取消设备上的激活 */
    void deleteAll(List<Long> ids, BatchClosed.Reason reason) {
        if (ids.isEmpty()) {
            return;
        }
        events.publishEvent(new BatchClosed(List.copyOf(ids), reason));
        jdbc.sql("delete from planning.batch_step_plan where batch_id in (:ids)").param("ids", ids).update();
        jdbc.sql("delete from planning.batch_work_order where batch_id in (:ids)").param("ids", ids).update();
        jdbc.sql("delete from planning.batch_material_change where batch_id in (:ids)").param("ids", ids).update();
        jdbc.sql("update planning.batch set parent_id = null where id in (:ids)").param("ids", ids).update();
        jdbc.sql("delete from planning.batch where id in (:ids)").param("ids", ids).update();
    }

    // ---------- 状态 ----------

    @Transactional
    BatchView release(long id, Integer version) {
        BatchRow b = q.lockBatch(id);
        OrderService.checkVersion(b.version(), version);
        Owner owner = ownerOf(b, true);
        requireOpen(owner);
        if (b.status() != BatchStatus.DRAFT) {
            throw BusinessException.conflict("planning.batch.notDraft", b.code());
        }
        if (b.parentId() != null) {
            BatchStatus parent = q.batch(b.parentId()).status();
            if (parent == BatchStatus.DRAFT) {
                throw BusinessException.conflict("planning.batch.parentNotReleased", b.code());
            }
        }
        return transition(b, "RELEASED", "RELEASE", """
                update planning.batch set status = 'RELEASED', released_by = :u, released_at = now(),
                    version = version + 1, updated_by = :u, updated_at = now() where id = :id""");
    }

    /** 撤回到草稿：还没开始生产、没有任何生产记录时才行 */
    @Transactional
    BatchView withdraw(long id, Integer version) {
        BatchRow b = q.lockBatch(id);
        OrderService.checkVersion(b.version(), version);
        ownerOf(b, true);
        if (b.status() != BatchStatus.RELEASED || b.startedAt() != null) {
            throw BusinessException.conflict("planning.batch.cannotWithdraw", b.code());
        }
        if (hasActiveChildren(id)) {
            throw BusinessException.conflict("planning.batch.hasChildren", b.code());
        }
        List<Long> woIds = jdbc.sql("select work_order_id from planning.batch_work_order where batch_id = :id")
                .param("id", id).query(Long.class).list();
        List<String> activities = new ArrayList<>();
        for (ProductionActivity a : q.activities()) {
            activities.addAll(a.releasedActivities(woIds, List.of(id)));
        }
        if (!activities.isEmpty()) {
            throw BusinessException.conflict("planning.batch.hasActivity", b.code(), activities.getFirst());
        }
        BatchView after = transition(b, "DRAFT", "WITHDRAW", """
                update planning.batch set status = 'DRAFT', released_by = null, released_at = null,
                    version = version + 1, updated_by = :u, updated_at = now() where id = :id""");
        events.publishEvent(new BatchClosed(List.of(id), BatchClosed.Reason.WITHDRAWN));
        return after;
    }

    @Transactional
    BatchView pause(long id, Integer version) {
        BatchRow b = q.lockBatch(id);
        OrderService.checkVersion(b.version(), version);
        if (b.status() != BatchStatus.RELEASED && b.status() != BatchStatus.IN_PROGRESS) {
            throw BusinessException.conflict("planning.batch.cannotPause", b.code());
        }
        return transition(b, "PAUSED", "PAUSE", """
                update planning.batch set status = 'PAUSED', version = version + 1, updated_by = :u,
                    updated_at = now() where id = :id""");
    }

    /** 继续：开始过生产的回到生产中，没开始过的回到已下达 */
    @Transactional
    BatchView resume(long id, Integer version) {
        BatchRow b = q.lockBatch(id);
        OrderService.checkVersion(b.version(), version);
        if (b.status() != BatchStatus.PAUSED) {
            throw BusinessException.conflict("planning.batch.notPaused", b.code());
        }
        String next = b.startedAt() == null ? "RELEASED" : "IN_PROGRESS";
        return transition(b, next, "RESUME", "update planning.batch set status = '" + next
                + "', version = version + 1, updated_by = :u, updated_at = now() where id = :id");
    }

    /** 完工：人工确认，不能强制；还有在制品、没报工报料的产出就不能完工 */
    @Transactional
    BatchView complete(long id, Integer version) {
        BatchRow b = q.lockBatch(id);
        OrderService.checkVersion(b.version(), version);
        ownerOf(b, true);
        if (b.status() == BatchStatus.DRAFT || b.status() == BatchStatus.COMPLETED) {
            throw BusinessException.conflict("planning.batch.cannotComplete", b.code());
        }
        List<String> open = new ArrayList<>();
        for (ProductionActivity a : q.activities()) {
            open.addAll(a.openItems(id));
        }
        if (!open.isEmpty()) {
            throw BusinessException.conflict("planning.batch.openItems", b.code(), String.join("；", open));
        }
        BatchView after = transition(b, "COMPLETED", "COMPLETE", """
                update planning.batch set status = 'COMPLETED', completed_by = :u, completed_at = now(),
                    version = version + 1, updated_by = :u, updated_at = now() where id = :id""");
        events.publishEvent(new BatchClosed(List.of(id), BatchClosed.Reason.COMPLETED));
        return after;
    }

    private BatchView transition(BatchRow before, String status, String action, String sql) {
        jdbc.sql(sql).param("u", CurrentUser.username()).param("id", before.id()).update();
        BatchView after = view(before.id());
        audit.record(ENTITY, before.id(), action, before.code(),
                Map.of("from", before.status().name(), "to", status));
        return after;
    }

    // ---------- 裂变 ----------

    /** 可以作为裂变起始工序的工序（订单里各工单的工序），带上这个工单 BOM 里的物料（选"换掉哪个物料"用） */
    @Transactional(readOnly = true)
    List<SplitOption> splitOptions(long parentId) {
        BatchRow parent = q.batch(parentId);
        List<Long> woIds = jdbc.sql("select work_order_id from planning.batch_work_order where batch_id = :id")
                .param("id", parentId).query(Long.class).list();
        if (woIds.isEmpty()) {
            return List.of();
        }
        Map<Long, List<MaterialOption>> bom = new HashMap<>();
        jdbc.sql("""
                        select work_order_id, material_id, material_code, material_name from planning.work_order_bom
                        where work_order_id in (:ids) order by work_order_id, line_no""")
                .param("ids", woIds)
                .query((rs, i) -> bom.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new MaterialOption(rs.getLong(2), rs.getString(3), rs.getString(4))))
                .list();
        Map<Long, SplitOption> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select s.operation_id, s.operation_code, s.operation_names::text, w.id, w.code
                        from planning.work_order_step s join planning.work_order w on w.id = s.work_order_id
                        where s.work_order_id in (:ids) and s.segment_kind = 'SEGMENT'
                        order by w.bom_level desc, w.seq, s.segment_no, s.seq""")
                .param("ids", woIds)
                .query((rs, i) -> result.putIfAbsent(rs.getLong(1), new SplitOption(rs.getLong(1), rs.getString(2),
                        q.names(rs.getString(3)), rs.getLong(4), rs.getString(5),
                        bom.getOrDefault(rs.getLong(4), List.of()))))
                .list();
        if (parent.startOperationId() != null) {
            // 子批次再裂变：只能从它自己的起始工序往后
            List<Long> allowed = jdbc.sql("select step_id from planning.batch_step_plan where batch_id = :id")
                    .param("id", parentId).query(Long.class).list();
            List<Long> ops = allowed.isEmpty() ? List.of() : jdbc.sql(
                            "select distinct operation_id from planning.work_order_step where id in (:ids)")
                    .param("ids", allowed).query(Long.class).list();
            result.keySet().retainAll(ops);
        }
        return new ArrayList<>(result.values());
    }

    @Transactional
    BatchView split(SplitInput input) {
        BatchRow parent = q.lockBatch(input.parentId());
        Owner owner = ownerOf(parent, true);
        requireOpen(owner);
        if (parent.status() == BatchStatus.DRAFT || parent.status() == BatchStatus.COMPLETED) {
            throw BusinessException.conflict("planning.batch.cannotSplit", parent.code());
        }
        if (splitOptions(parent.id()).stream().noneMatch(o -> o.operationId() == input.startOperationId())) {
            throw new BusinessException("planning.batch.startOperationInvalid", parent.code());
        }
        checkSplitQuantity(parent, input.quantity(), null);
        checkDates(input.planStart(), input.planEnd());
        String code = StringUtils.hasText(input.code()) ? input.code().strip() : nextChildCode(parent);
        checkCodeFree(code, null);
        String user = CurrentUser.username();
        long id = insert(code, parent.orderId(), parent.id(), input.startOperationId(), input.quantity(),
                input.planStart(), input.planEnd(), BatchStatus.DRAFT, input.reason().name(),
                blank(input.deviation()), blank(input.remark()), user);
        for (MaterialChangeInput c : input.materialChanges() == null ? List.<MaterialChangeInput>of()
                : input.materialChanges()) {
            q.materialCatalog().findById(c.toMaterialId())
                    .orElseThrow(() -> BusinessException.notFound("planning.productNotFound",
                            String.valueOf(c.toMaterialId())));
            jdbc.sql("""
                            insert into planning.batch_material_change (batch_id, operation_id, from_material_id,
                                to_material_id, remark)
                            values (:b, :op, :from, :to, :remark)""")
                    .param("b", id).param("op", input.startOperationId()).param("from", c.fromMaterialId())
                    .param("to", c.toMaterialId()).param("remark", blank(c.remark())).update();
        }
        if (parent.orderId() == null) {
            linkStandalone(id, owner.workOrderId(), input.quantity());
        }
        engine.replan(owner.orderId(), owner.workOrderId());
        BatchView after = view(id);
        audit.record(ENTITY, id, "SPLIT", code, Map.of("parent", parent.code(), "after", after));
        return after;
    }

    private String nextChildCode(BatchRow parent) {
        for (int n = 1; n < 1000; n++) {
            String code = parent.code() + "-" + n;
            boolean taken = jdbc.sql("select count(*) from planning.batch where lower(code) = lower(:c) and not deleted")
                    .param("c", code).query(Integer.class).single() > 0;
            if (!taken) {
                return code;
            }
        }
        throw BusinessException.conflict("planning.batch.codeDuplicated", parent.code());
    }

    // ---------- 工具 ----------

    private long insert(String code, Long orderId, Long parentId, Long startOperationId, BigDecimal quantity,
                        LocalDate start, LocalDate end, BatchStatus status, String splitReason, String deviation,
                        String remark, String user) {
        boolean released = status == BatchStatus.RELEASED;
        return jdbc.sql("""
                        insert into planning.batch (code, order_id, parent_id, start_operation_id, quantity, plan_start,
                            plan_end, status, split_reason, deviation, released_by, released_at, remark, created_by,
                            created_at, updated_by, updated_at)
                        values (:code, :order, :parent, :startOp, :qty, :start, :end, :status, :reason, :deviation,
                            :releasedBy, case when :released then now() end, :remark, :u, now(), :u, now())
                        returning id""")
                .param("code", code).param("order", orderId).param("parent", parentId).param("startOp", startOperationId)
                .param("qty", quantity).param("start", start).param("end", end).param("status", status.name())
                .param("reason", splitReason).param("deviation", deviation)
                .param("releasedBy", released ? user : null).param("released", released)
                .param("remark", remark).param("u", user)
                .query(Long.class).single();
    }

    /** 不属于订单的批次：先登记它属于哪个工单（replan 按它找批次） */
    private void linkStandalone(long batchId, long workOrderId, BigDecimal quantity) {
        jdbc.sql("""
                        insert into planning.batch_work_order (batch_id, work_order_id, quantity) values (:b, :w, :q)
                        on conflict do nothing""")
                .param("b", batchId).param("w", workOrderId).param("q", quantity).update();
    }

    /** 批次计划数量合计（不含裂变批次）不能超过订单数量 ×（1 + 允许超出比例） */
    private void checkTotal(Owner owner, BigDecimal quantity, Long selfId) {
        BigDecimal others;
        if (owner.orderId() != null) {
            others = jdbc.sql("""
                            select coalesce(sum(quantity), 0) from planning.batch
                            where order_id = :o and parent_id is null and not deleted and id <> coalesce(:self, -1)""")
                    .param("o", owner.orderId()).param("self", selfId).query(BigDecimal.class).single();
        } else {
            others = jdbc.sql("""
                            select coalesce(sum(b.quantity), 0) from planning.batch b
                            join planning.batch_work_order bw on bw.batch_id = b.id
                            where bw.work_order_id = :w and b.order_id is null and b.parent_id is null and not b.deleted
                              and b.id <> coalesce(:self, -1)""")
                    .param("w", owner.workOrderId()).param("self", selfId).query(BigDecimal.class).single();
        }
        int percent = config.integer(PlanningDeclarations.BATCH_OVER_PERCENT);
        BigDecimal limit = owner.quantity().multiply(BigDecimal.ONE.add(BigDecimal.valueOf(percent).divide(HUNDRED)));
        if (others.add(quantity).compareTo(limit) > 0) {
            throw BusinessException.conflict("planning.batch.overOrder", owner.code(),
                    plain(limit.subtract(others).max(BigDecimal.ZERO)), percent);
        }
    }

    /** 子批次数量合计不能超过父批次 */
    private void checkSplitQuantity(BatchRow parent, BigDecimal quantity, Long selfId) {
        BigDecimal others = jdbc.sql("""
                        select coalesce(sum(quantity), 0) from planning.batch
                        where parent_id = :p and not deleted and id <> coalesce(:self, -1)""")
                .param("p", parent.id()).param("self", selfId).query(BigDecimal.class).single();
        if (others.add(quantity).compareTo(parent.quantity()) > 0) {
            throw BusinessException.conflict("planning.batch.overParent", parent.code(),
                    plain(parent.quantity().subtract(others).max(BigDecimal.ZERO)));
        }
    }

    private boolean hasChildren(long id) {
        return jdbc.sql("select count(*) from planning.batch where parent_id = :id and not deleted")
                .param("id", id).query(Integer.class).single() > 0;
    }

    private boolean hasActiveChildren(long id) {
        return jdbc.sql("select count(*) from planning.batch where parent_id = :id and not deleted and status <> 'DRAFT'")
                .param("id", id).query(Integer.class).single() > 0;
    }

    private void checkCodeFree(String code, Long selfId) {
        boolean taken = jdbc.sql("""
                        select count(*) from planning.batch
                        where lower(code) = lower(:code) and not deleted and id <> coalesce(:self, -1)""")
                .param("code", code).param("self", selfId).query(Integer.class).single() > 0;
        if (taken) {
            throw BusinessException.conflict("planning.batch.codeDuplicated", code);
        }
    }

    private static void checkDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new BusinessException("planning.datesInvalid");
        }
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static String blank(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    /** 全局配置的分批方式（订单、工单下达时读取） */
    BatchMode configuredMode() {
        return BatchMode.valueOf(config.text(PlanningDeclarations.BATCH_MODE));
    }
}
