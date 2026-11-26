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
import com.wisdytech.mes.planning.order.OrderDtos.BomLineView;
import com.wisdytech.mes.planning.order.OrderDtos.CompleteRequest;
import com.wisdytech.mes.planning.order.OrderDtos.OrderStatus;
import com.wisdytech.mes.planning.order.OrderDtos.ReleasePreview;
import com.wisdytech.mes.planning.order.OrderDtos.ReleaseRequest;
import com.wisdytech.mes.planning.order.OrderDtos.StepView;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderDetail;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderInput;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderSearch;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderView;
import com.wisdytech.mes.planning.order.PlanningQueries.BatchRow;
import com.wisdytech.mes.planning.order.PlanningQueries.WorkOrderRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产工单（2026-11-24 决策）：
 * <ul>
 *   <li>订单下的工单由订单下达时按 BOM 层级拆出来，没有手工按钮，状态跟着批次和订单变；</li>
 *   <li>不属于订单的工单（ERP 直接下发、又不带上级订单号）可以单独新建、下达、撤回、完工，
 *       规则和订单一样；下达时只冻结它自己的 BOM 和工艺流程，BOM 里的半成品不再拆（ERP 会另外下发）。</li>
 * </ul>
 */
@Service
class WorkOrderService {

    static final String ENTITY = "planning.workOrder";
    private static final TypeReference<List<Map<String, Object>>> LIST = new TypeReference<>() {
    };

    private final PlanningQueries q;
    private final JdbcClient jdbc;
    private final ReleaseEngine engine;
    private final BatchService batches;
    private final AuditLog audit;
    private final CodeGenerator codes;
    private final JsonMapper json;

    WorkOrderService(PlanningQueries q, ReleaseEngine engine, BatchService batches, AuditLog audit,
                     CodeGenerator codes, JsonMapper json) {
        this.q = q;
        this.jdbc = q.jdbc();
        this.engine = engine;
        this.batches = batches;
        this.audit = audit;
        this.codes = codes;
        this.json = json;
    }

    @Transactional(readOnly = true)
    PageResult<WorkOrderView> search(WorkOrderSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where not w.deleted");
        Map<String, Object> params = new HashMap<>();
        if (StringUtils.hasText(s.keyword())) {
            where.append(" and lower(w.code) like :kw");
            params.put("kw", "%" + s.keyword().strip().toLowerCase() + "%");
        }
        if (s.materialId() != null) {
            where.append(" and w.material_id = :m");
            params.put("m", s.materialId());
        }
        if (s.statuses() != null && !s.statuses().isEmpty()) {
            where.append(" and w.status in (:statuses)");
            params.put("statuses", s.statuses().stream().map(Enum::name).toList());
        }
        if (s.orderId() != null) {
            where.append(" and w.order_id = :order");
            params.put("order", s.orderId());
        }
        if (Boolean.TRUE.equals(s.standalone())) {
            where.append(" and w.order_id is null");
        }
        long total = jdbc.sql("select count(*) from planning.work_order w" + where).params(params)
                .query(Long.class).single();
        List<WorkOrderRow> rows = jdbc.sql("select " + PlanningQueries.WO_COLUMNS + " from planning.work_order w"
                        + where + " order by w.created_at desc, w.order_id, w.seq limit :limit offset :offset")
                .params(params).param("limit", size).param("offset", (page - 1) * size)
                .query(PlanningQueries::workOrderRow).list();
        return new PageResult<>(q.workOrderViews(rows), total, page, size);
    }

    @Transactional(readOnly = true)
    WorkOrderDetail get(long id) {
        WorkOrderRow w = q.workOrder(id);
        Map<Long, String> childCodes = new HashMap<>();
        jdbc.sql("select id, code from planning.work_order where parent_id = :id and not deleted").param("id", id)
                .query((rs, i) -> childCodes.put(rs.getLong(1), rs.getString(2))).list();
        List<BomLineView> bom = jdbc.sql("""
                        select line_no, operation_code, material_id, material_code, material_name, material_type,
                               quantity, unit, process_loss, operational_loss, fixed_loss, standard_quantity,
                               required_quantity, allow_mix, alternates::text, child_work_order_id
                        from planning.work_order_bom where work_order_id = :id order by line_no""")
                .param("id", id)
                .query((rs, i) -> {
                    Long child = (Long) rs.getObject(16);
                    return new BomLineView(rs.getInt(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getBigDecimal(7), rs.getString(8),
                            rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12),
                            rs.getBigDecimal(13), rs.getBoolean(14), json.readValue(rs.getString(15), LIST), child,
                            child == null ? null : childCodes.get(child));
                })
                .list();
        List<StepView> steps = jdbc.sql("""
                        select id, segment_id, segment_kind, segment_no, seq, operation_id, operation_code,
                               operation_names::text, yield_percent, wip_unit
                        from planning.work_order_step where work_order_id = :id order by segment_no, seq""")
                .param("id", id)
                .query((rs, i) -> new StepView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4),
                        rs.getInt(5), rs.getLong(6), rs.getString(7), q.names(rs.getString(8)), rs.getBigDecimal(9),
                        rs.getString(10)))
                .list();
        List<BatchRow> batchRows = jdbc.sql("select " + PlanningQueries.BATCH_COLUMNS + """
                         from planning.batch b where not b.deleted and exists (select 1 from planning.batch_work_order bw
                        where bw.batch_id = b.id and bw.work_order_id = :id) order by b.code""")
                .param("id", id).query(PlanningQueries::batchRow).list();
        return new WorkOrderDetail(q.workOrderViews(List.of(w)).getFirst(), bom, steps, q.batchViews(batchRows));
    }

    private WorkOrderView view(long id) {
        return q.workOrderViews(List.of(q.workOrder(id))).getFirst();
    }

    private WorkOrderRow standalone(long id) {
        WorkOrderRow w = q.lockWorkOrder(id);
        if (w.orderId() != null) {
            throw BusinessException.conflict("planning.workOrder.belongsToOrder", w.code(), w.orderId());
        }
        return w;
    }

    @Transactional
    WorkOrderView create(WorkOrderInput input) {
        MaterialInfo m = checkMaterial(input.materialId());
        checkRoute(input.materialId(), input.routeId());
        checkDates(input);
        String code = StringUtils.hasText(input.code()) ? input.code().strip()
                : codes.next(PlanningDeclarations.WORK_ORDER_NO);
        checkCodeFree(code, null);
        long id = jdbc.sql("""
                        insert into planning.work_order (code, material_id, quantity, unit, route_id, plan_start,
                            plan_end, batch_mode, status, remark, created_by, created_at, updated_by, updated_at)
                        values (:code, :m, :qty, :unit, :route, :start, :end, :mode, 'DRAFT', :remark, :u, now(), :u,
                            now())
                        returning id""")
                .param("code", code).param("m", m.id()).param("qty", input.quantity()).param("unit", m.unit())
                .param("route", input.routeId()).param("start", input.planStart()).param("end", input.planEnd())
                .param("mode", batches.configuredMode().name())
                .param("remark", OrderService.blank(input.remark())).param("u", CurrentUser.username())
                .query(Long.class).single();
        WorkOrderView after = view(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", after));
        return after;
    }

    @Transactional
    WorkOrderView update(long id, WorkOrderInput input) {
        WorkOrderRow before = q.lockWorkOrder(id);
        OrderService.checkVersion(before.version(), input.version());
        checkDates(input);
        String user = CurrentUser.username();
        if (before.orderId() == null && before.status() == OrderStatus.DRAFT) {
            MaterialInfo m = checkMaterial(input.materialId());
            checkRoute(input.materialId(), input.routeId());
            String code = StringUtils.hasText(input.code()) ? input.code().strip() : before.code();
            checkCodeFree(code, id);
            jdbc.sql("""
                            update planning.work_order set code = :code, material_id = :m, quantity = :qty, unit = :unit,
                                route_id = :route, plan_start = :start, plan_end = :end,
                                remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("code", code).param("m", m.id()).param("qty", input.quantity()).param("unit", m.unit())
                    .param("route", input.routeId()).param("start", input.planStart()).param("end", input.planEnd())
                    .param("remark", OrderService.blank(input.remark())).param("u", user).param("id", id).update();
        } else if (before.status() == OrderStatus.COMPLETED) {
            throw BusinessException.conflict("planning.workOrder.completed", before.code());
        } else {
            // 已下达（或属于订单）：只能改计划日期和备注
            boolean structural = !input.materialId().equals(before.materialId())
                    || input.quantity().compareTo(before.quantity()) != 0
                    || (StringUtils.hasText(input.code()) && !input.code().strip().equals(before.code()));
            if (structural) {
                throw BusinessException.conflict("planning.workOrder.releasedFieldsLocked", before.code());
            }
            jdbc.sql("""
                            update planning.work_order set plan_start = :start, plan_end = :end, remark = :remark,
                                version = version + 1, updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("start", input.planStart()).param("end", input.planEnd())
                    .param("remark", OrderService.blank(input.remark())).param("u", user).param("id", id).update();
        }
        WorkOrderView after = view(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        WorkOrderRow before = standalone(id);
        if (before.status() != OrderStatus.DRAFT) {
            throw BusinessException.conflict("planning.workOrder.notDraft", before.code());
        }
        jdbc.sql("update planning.work_order set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    @Transactional(readOnly = true)
    ReleasePreview releasePreview(long id) {
        WorkOrderRow w = q.workOrder(id);
        Map<String, Long> routes = w.routeId() == null ? Map.of() : Map.of("0", w.routeId());
        return new ReleasePreview(engine.preview(engine.explode(w.materialId(), w.quantity(), routes, Set.of(), false)));
    }

    @Transactional
    WorkOrderDetail release(long id, ReleaseRequest request) {
        WorkOrderRow w = standalone(id);
        OrderService.checkVersion(w.version(), request.version());
        if (w.status() != OrderStatus.DRAFT) {
            throw BusinessException.conflict("planning.workOrder.notDraft", w.code());
        }
        Map<String, Long> routes = new HashMap<>();
        if (w.routeId() != null) {
            routes.put("0", w.routeId());
        }
        if (request.routes() != null && request.routes().get("0") != null) {
            routes.put("0", request.routes().get("0"));
        }
        List<ReleaseEngine.Node> nodes = engine.explode(w.materialId(), w.quantity(), routes, Set.of(), false);
        ReleaseEngine.requireNoProblems(nodes);
        ReleaseEngine.Node node = nodes.getFirst();
        String user = CurrentUser.username();
        BatchMode mode = batches.configuredMode();
        jdbc.sql("""
                        update planning.work_order set status = 'RELEASED', bom_id = :bom, bom_revision = :bomRev,
                            route_id = :route, route_revision = :routeRev, batch_mode = :mode, released_by = :u,
                            released_at = now(),
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("bom", node.bom == null ? null : node.bom.id())
                .param("bomRev", node.bom == null ? null : node.bom.revision())
                .param("route", node.route.id()).param("routeRev", node.route.revision())
                .param("mode", mode.name()).param("u", user).param("id", id).update();
        engine.writeSnapshot(id, node, Map.of());
        if (mode == BatchMode.SINGLE) {
            batches.createReleased(null, id, w.quantity(), w.planStart(), w.planEnd(), user);
        }
        WorkOrderDetail after = get(id);
        audit.record(ENTITY, id, "RELEASE", w.code(),
                Map.of("batches", after.batches().stream().map(OrderDtos.BatchView::code).toList()));
        return after;
    }

    @Transactional
    WorkOrderView withdraw(long id, Integer version) {
        WorkOrderRow w = standalone(id);
        OrderService.checkVersion(w.version(), version);
        if (w.status() != OrderStatus.RELEASED) {
            throw BusinessException.conflict("planning.workOrder.cannotWithdraw", w.code());
        }
        List<BatchRow> batchRows = q.batchesOf(null, id);
        for (BatchRow b : batchRows) {
            if (b.startedAt() != null || b.status() == BatchStatus.IN_PROGRESS || b.status() == BatchStatus.PAUSED
                    || b.status() == BatchStatus.COMPLETED) {
                throw BusinessException.conflict("planning.order.batchStarted", w.code(), b.code());
            }
        }
        List<Long> batchIds = batchRows.stream().map(BatchRow::id).toList();
        List<String> activities = new ArrayList<>();
        for (ProductionActivity a : q.activities()) {
            activities.addAll(a.releasedActivities(List.of(id), batchIds));
        }
        if (!activities.isEmpty()) {
            throw BusinessException.conflict("planning.order.hasActivity", w.code(), activities.getFirst());
        }
        batches.deleteAll(batchIds, BatchClosed.Reason.WITHDRAWN);
        engine.deleteWorkOrders(List.of(id), true);
        jdbc.sql("""
                        update planning.work_order set status = 'DRAFT', bom_id = null, bom_revision = null,
                            route_revision = null, released_by = null, released_at = null, version = version + 1,
                            updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("u", CurrentUser.username()).param("id", id).update();
        WorkOrderView after = view(id);
        audit.record(ENTITY, id, "WITHDRAW", w.code(), Map.of("batches", batchIds));
        return after;
    }

    @Transactional
    WorkOrderView complete(long id, CompleteRequest request) {
        WorkOrderRow w = standalone(id);
        OrderService.checkVersion(w.version(), request.version());
        if (w.status() != OrderStatus.RELEASED && w.status() != OrderStatus.IN_PROGRESS) {
            throw BusinessException.conflict("planning.workOrder.cannotComplete", w.code());
        }
        for (BatchRow b : q.batchesOf(null, id)) {
            if (b.status() != BatchStatus.COMPLETED) {
                throw BusinessException.conflict("planning.order.batchNotCompleted", w.code(), b.code());
            }
        }
        BigDecimal good = q.goodQuantity(id, null);
        boolean shortShipped = good.compareTo(w.quantity()) < 0;
        String reason = OrderService.blank(request.shortReason());
        if (shortShipped && reason == null) {
            throw new BusinessException("planning.order.shortReasonRequired",
                    good.stripTrailingZeros().toPlainString(), w.quantity().stripTrailingZeros().toPlainString());
        }
        String user = CurrentUser.username();
        jdbc.sql("""
                        update planning.work_order set status = 'COMPLETED', short_reason = :reason, completed_by = :u,
                            completed_at = now(), version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("reason", shortShipped ? reason : null).param("u", user).param("id", id).update();
        WorkOrderView after = view(id);
        audit.record(ENTITY, id, "COMPLETE", w.code(), Map.of("after", after));
        return after;
    }

    private MaterialInfo checkMaterial(long materialId) {
        MaterialInfo m = q.materialCatalog().findById(materialId)
                .orElseThrow(() -> BusinessException.notFound("planning.productNotFound", String.valueOf(materialId)));
        if (!"PRODUCT".equals(m.type())) {
            throw new BusinessException("planning.notProduct", m.code());
        }
        if (!m.isReferenceable()) {
            throw new BusinessException("planning.release.materialNotActive", m.code());
        }
        return m;
    }

    private void checkRoute(long materialId, Long routeId) {
        if (routeId != null && q.definitions().activeRoutes(materialId).stream().noneMatch(r -> r.id() == routeId)) {
            throw new BusinessException("planning.workOrder.routeInvalid");
        }
    }

    private static void checkDates(WorkOrderInput input) {
        if (input.planStart() != null && input.planEnd() != null && input.planEnd().isBefore(input.planStart())) {
            throw new BusinessException("planning.datesInvalid");
        }
    }

    private void checkCodeFree(String code, Long selfId) {
        boolean taken = jdbc.sql("""
                        select count(*) from planning.work_order
                        where lower(code) = lower(:code) and not deleted and id <> coalesce(:self, -1)""")
                .param("code", code).param("self", selfId).query(Integer.class).single() > 0;
        if (taken) {
            throw BusinessException.conflict("planning.workOrder.codeDuplicated", code);
        }
    }
}
