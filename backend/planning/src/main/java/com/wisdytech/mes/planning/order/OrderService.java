package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.planning.BatchClosed;
import com.wisdytech.mes.planning.ProductionActivity;
import com.wisdytech.mes.planning.order.OrderDtos.BatchMode;
import com.wisdytech.mes.planning.order.OrderDtos.BatchStatus;
import com.wisdytech.mes.planning.order.OrderDtos.CompleteRequest;
import com.wisdytech.mes.planning.order.OrderDtos.OrderDetail;
import com.wisdytech.mes.planning.order.OrderDtos.OrderInput;
import com.wisdytech.mes.planning.order.OrderDtos.OrderSearch;
import com.wisdytech.mes.planning.order.OrderDtos.OrderStatus;
import com.wisdytech.mes.planning.order.OrderDtos.OrderView;
import com.wisdytech.mes.planning.order.OrderDtos.ReleasePreview;
import com.wisdytech.mes.planning.order.OrderDtos.ReleaseRequest;
import com.wisdytech.mes.planning.order.PlanningQueries.BatchRow;
import com.wisdytech.mes.planning.order.PlanningQueries.OrderRow;
import com.wisdytech.mes.planning.order.PlanningQueries.WorkOrderRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * 生产订单的业务规则（2026-11-24 决策）：
 * <ul>
 *   <li>草稿 → 已下达 → 生产中 → 已完工（最终状态）；草稿可以改全部、可以删除，下达后只能改日期和备注；</li>
 *   <li>下达在一个事务里按 BOM 层级拆工单、冻结快照、整单一批时建批次，任何一步失败全部回滚；</li>
 *   <li>撤回：没有生产记录、没有领料记录、批次都没开始时才行，工单、快照、批次全部删掉；</li>
 *   <li>完工：人工确认，批次必须都已完工（草稿批次先删除）；完成数不够订单数量必须填短交原因；完工后不能再加批次。</li>
 * </ul>
 */
@Service
class OrderService {

    static final String ENTITY = "planning.order";

    private final PlanningQueries q;
    private final JdbcClient jdbc;
    private final ReleaseEngine engine;
    private final BatchService batches;
    private final AuditLog audit;
    private final CodeGenerator codes;

    OrderService(PlanningQueries q, ReleaseEngine engine, BatchService batches, AuditLog audit,
                 CodeGenerator codes) {
        this.q = q;
        this.jdbc = q.jdbc();
        this.engine = engine;
        this.batches = batches;
        this.audit = audit;
        this.codes = codes;
    }

    @Transactional(readOnly = true)
    PageResult<OrderView> search(OrderSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where not o.deleted");
        Map<String, Object> params = new HashMap<>();
        if (StringUtils.hasText(s.keyword())) {
            where.append(" and lower(o.code) like :kw");
            params.put("kw", "%" + s.keyword().strip().toLowerCase() + "%");
        }
        if (s.productId() != null) {
            where.append(" and o.product_id = :product");
            params.put("product", s.productId());
        }
        if (s.statuses() != null && !s.statuses().isEmpty()) {
            where.append(" and o.status in (:statuses)");
            params.put("statuses", s.statuses().stream().map(Enum::name).toList());
        }
        if (s.planId() != null) {
            where.append(" and o.plan_id = :plan");
            params.put("plan", s.planId());
        }
        long total = jdbc.sql("select count(*) from planning.production_order o" + where).params(params)
                .query(Long.class).single();
        List<OrderRow> rows = jdbc.sql("select " + PlanningQueries.ORDER_COLUMNS + " from planning.production_order o"
                        + where + " order by o.created_at desc, o.id desc limit :limit offset :offset")
                .params(params).param("limit", size).param("offset", (page - 1) * size)
                .query(PlanningQueries::orderRow).list();
        return new PageResult<>(q.orderViews(rows), total, page, size);
    }

    @Transactional(readOnly = true)
    OrderDetail get(long id) {
        OrderRow row = q.order(id);
        return new OrderDetail(q.orderViews(List.of(row)).getFirst(),
                q.workOrderViews(q.workOrdersOf(id)), q.batchViews(q.batchesOf(id, null)));
    }

    private OrderView view(long id) {
        return q.orderViews(List.of(q.order(id))).getFirst();
    }

    @Transactional
    OrderView create(OrderInput input) {
        checkProduct(input.productId());
        checkPlan(input.planId());
        checkDates(input);
        String code = StringUtils.hasText(input.code()) ? input.code().strip() : codes.next(PlanningDeclarations.ORDER_NO);
        checkCodeFree(code, null);
        long id = jdbc.sql("""
                        insert into planning.production_order (code, plan_id, product_id, quantity, plan_start,
                            plan_end, batch_mode, remark, created_by, created_at, updated_by, updated_at)
                        values (:code, :plan, :product, :qty, :start, :end, :mode, :remark, :u, now(), :u, now())
                        returning id""")
                .param("code", code).param("plan", input.planId()).param("product", input.productId())
                .param("qty", input.quantity()).param("start", input.planStart())
                .param("end", input.planEnd())
                .param("mode", batches.configuredMode().name())
                .param("remark", blank(input.remark())).param("u", CurrentUser.username())
                .query(Long.class).single();
        OrderView after = view(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", after));
        return after;
    }

    /** 草稿可以改全部；下达后（未完工）只能改计划日期、所属计划和备注 */
    @Transactional
    OrderView update(long id, OrderInput input) {
        OrderRow before = q.lockOrder(id);
        checkVersion(before.version(), input.version());
        checkDates(input);
        String user = CurrentUser.username();
        if (before.status() == OrderStatus.DRAFT) {
            checkProduct(input.productId());
            checkPlan(input.planId());
            String code = StringUtils.hasText(input.code()) ? input.code().strip() : before.code();
            checkCodeFree(code, id);
            jdbc.sql("""
                            update planning.production_order set code = :code, plan_id = :plan, product_id = :product,
                                quantity = :qty, plan_start = :start, plan_end = :end,
                                remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("code", code).param("plan", input.planId()).param("product", input.productId())
                    .param("qty", input.quantity()).param("start", input.planStart())
                    .param("end", input.planEnd())
                    .param("remark", blank(input.remark())).param("u", user).param("id", id)
                    .update();
        } else if (before.status() == OrderStatus.COMPLETED) {
            throw BusinessException.conflict("planning.order.completed", before.code());
        } else {
            boolean structural = !input.productId().equals(before.productId())
                    || input.quantity().compareTo(before.quantity()) != 0
                    || (StringUtils.hasText(input.code()) && !input.code().strip().equals(before.code()));
            if (structural) {
                throw BusinessException.conflict("planning.order.releasedFieldsLocked", before.code());
            }
            checkPlan(input.planId());
            jdbc.sql("""
                            update planning.production_order set plan_id = :plan, plan_start = :start,
                                plan_end = :end, remark = :remark, version = version + 1, updated_by = :u,
                                updated_at = now()
                            where id = :id""")
                    .param("plan", input.planId()).param("start", input.planStart())
                    .param("end", input.planEnd()).param("remark", blank(input.remark())).param("u", user)
                    .param("id", id).update();
        }
        OrderView after = view(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        OrderRow before = q.lockOrder(id);
        if (before.status() != OrderStatus.DRAFT) {
            throw BusinessException.conflict("planning.order.notDraft", before.code());
        }
        jdbc.sql("update planning.production_order set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    // ---------- 下达 ----------

    @Transactional(readOnly = true)
    ReleasePreview releasePreview(long id) {
        OrderRow order = q.order(id);
        return new ReleasePreview(engine.preview(engine.explode(order.productId(), order.quantity(), Map.of(),
                java.util.Set.of(), true)));
    }

    @Transactional
    OrderDetail release(long id, ReleaseRequest request) {
        OrderRow order = q.lockOrder(id);
        checkVersion(order.version(), request.version());
        if (order.status() != OrderStatus.DRAFT) {
            throw BusinessException.conflict("planning.order.notDraft", order.code());
        }
        MaterialInfo product = q.materialCatalog().findById(order.productId())
                .orElseThrow(() -> BusinessException.notFound("planning.productNotFound",
                        String.valueOf(order.productId())));
        if (!product.isReferenceable()) {
            throw new BusinessException("planning.release.materialNotActive", product.code());
        }
        List<ReleaseEngine.Node> nodes = engine.explode(order.productId(), order.quantity(),
                request.routes() == null ? Map.of() : request.routes(),
                request.excluded() == null ? java.util.Set.of() : new HashSet<>(request.excluded()), true);
        ReleaseEngine.requireNoProblems(nodes);
        String user = CurrentUser.username();
        Map<String, Long> ids = engine.writeWorkOrders(id, order.code(), nodes, order.planStart(), order.planEnd(), user);
        BatchMode mode = batches.configuredMode();
        jdbc.sql("""
                        update planning.production_order set status = 'RELEASED', batch_mode = :mode, released_by = :u,
                            released_at = now(), version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("mode", mode.name()).param("u", user).param("id", id).update();
        if (mode == BatchMode.SINGLE) {
            batches.createReleased(id, null, order.quantity(), order.planStart(), order.planEnd(), user);
        }
        OrderDetail after = get(id);
        audit.record(ENTITY, id, "RELEASE", order.code(), Map.of("workOrders", ids.values(),
                "batches", after.batches().stream().map(OrderDtos.BatchView::code).toList()));
        return after;
    }

    /** 撤回：回到草稿，工单、快照、批次全部删掉 */
    @Transactional
    OrderView withdraw(long id, Integer version) {
        OrderRow order = q.lockOrder(id);
        checkVersion(order.version(), version);
        if (order.status() != OrderStatus.RELEASED) {
            throw BusinessException.conflict("planning.order.cannotWithdraw", order.code());
        }
        List<BatchRow> batchRows = q.batchesOf(id, null);
        for (BatchRow b : batchRows) {
            if (b.startedAt() != null || b.status() == BatchStatus.IN_PROGRESS || b.status() == BatchStatus.PAUSED
                    || b.status() == BatchStatus.COMPLETED) {
                throw BusinessException.conflict("planning.order.batchStarted", order.code(), b.code());
            }
        }
        List<Long> woIds = q.workOrdersOf(id).stream().map(WorkOrderRow::id).toList();
        List<Long> batchIds = batchRows.stream().map(BatchRow::id).toList();
        List<String> activities = new ArrayList<>();
        for (ProductionActivity a : q.activities()) {
            activities.addAll(a.releasedActivities(woIds, batchIds));
        }
        if (!activities.isEmpty()) {
            throw BusinessException.conflict("planning.order.hasActivity", order.code(), activities.getFirst());
        }
        batches.deleteAll(batchIds, BatchClosed.Reason.WITHDRAWN);
        engine.deleteWorkOrders(woIds, false);
        jdbc.sql("""
                        update planning.production_order set status = 'DRAFT', released_by = null, released_at = null,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("u", CurrentUser.username()).param("id", id).update();
        OrderView after = view(id);
        audit.record(ENTITY, id, "WITHDRAW", order.code(), Map.of("workOrders", woIds, "batches", batchIds));
        return after;
    }

    /** 完工：批次都已完工；完成数不够订单数量要填短交原因 */
    @Transactional
    OrderView complete(long id, CompleteRequest request) {
        OrderRow order = q.lockOrder(id);
        checkVersion(order.version(), request.version());
        if (order.status() != OrderStatus.RELEASED && order.status() != OrderStatus.IN_PROGRESS) {
            throw BusinessException.conflict("planning.order.cannotComplete", order.code());
        }
        for (BatchRow b : q.batchesOf(id, null)) {
            if (b.status() != BatchStatus.COMPLETED) {
                throw BusinessException.conflict("planning.order.batchNotCompleted", order.code(), b.code());
            }
        }
        OrderView view = view(id);
        boolean shortShipped = view.completedQuantity().compareTo(order.quantity()) < 0;
        String reason = blank(request.shortReason());
        if (shortShipped && reason == null) {
            throw new BusinessException("planning.order.shortReasonRequired", view.completedQuantity().stripTrailingZeros()
                    .toPlainString(), order.quantity().stripTrailingZeros().toPlainString());
        }
        String user = CurrentUser.username();
        jdbc.sql("""
                        update planning.production_order set status = 'COMPLETED', short_reason = :reason,
                            completed_by = :u, completed_at = now(), version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id""")
                .param("reason", shortShipped ? reason : null).param("u", user).param("id", id).update();
        jdbc.sql("""
                        update planning.work_order set status = 'COMPLETED', completed_by = :u, completed_at = now(),
                            version = version + 1, updated_by = :u, updated_at = now()
                        where order_id = :id and not deleted""")
                .param("u", user).param("id", id).update();
        OrderView after = view(id);
        audit.record(ENTITY, id, "COMPLETE", order.code(), Map.of("before", view, "after", after));
        return after;
    }

    // ---------- 校验 ----------

    private void checkProduct(long productId) {
        MaterialInfo m = q.materialCatalog().findById(productId)
                .orElseThrow(() -> BusinessException.notFound("planning.productNotFound", String.valueOf(productId)));
        if (!"PRODUCT".equals(m.type())) {
            throw new BusinessException("planning.notProduct", m.code());
        }
        if (!m.isReferenceable()) {
            throw new BusinessException("planning.release.materialNotActive", m.code());
        }
    }

    private void checkPlan(Long planId) {
        if (planId == null) {
            return;
        }
        boolean exists = jdbc.sql("select count(*) from planning.plan where id = :id and not deleted")
                .param("id", planId).query(Integer.class).single() > 0;
        if (!exists) {
            throw BusinessException.notFound("planning.plan.notFound", String.valueOf(planId));
        }
    }

    private static void checkDates(OrderInput input) {
        if (input.planStart() != null && input.planEnd() != null && input.planEnd().isBefore(input.planStart())) {
            throw new BusinessException("planning.datesInvalid");
        }
    }

    private void checkCodeFree(String code, Long selfId) {
        boolean taken = jdbc.sql("""
                        select count(*) from planning.production_order
                        where lower(code) = lower(:code) and not deleted and id <> coalesce(:self, -1)""")
                .param("code", code).param("self", selfId).query(Integer.class).single() > 0;
        if (taken) {
            throw BusinessException.conflict("planning.order.codeDuplicated", code);
        }
    }

    static void checkVersion(int current, Integer requested) {
        if (requested == null || requested != current) {
            throw BusinessException.staleVersion();
        }
    }

    static String blank(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    static BigDecimal zeroIfNull(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
