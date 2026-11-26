package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.ProductDefinitions;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.planning.ProductionActivity;
import com.wisdytech.mes.planning.order.OrderDtos.BatchMode;
import com.wisdytech.mes.planning.order.OrderDtos.BatchStatus;
import com.wisdytech.mes.planning.order.OrderDtos.BatchView;
import com.wisdytech.mes.planning.order.OrderDtos.BatchWorkOrderView;
import com.wisdytech.mes.planning.order.OrderDtos.MaterialChangeView;
import com.wisdytech.mes.planning.order.OrderDtos.OrderStatus;
import com.wisdytech.mes.planning.order.OrderDtos.OrderView;
import com.wisdytech.mes.planning.order.OrderDtos.ProductRef;
import com.wisdytech.mes.planning.order.OrderDtos.Source;
import com.wisdytech.mes.planning.order.OrderDtos.SplitReason;
import com.wisdytech.mes.planning.order.OrderDtos.WorkOrderView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 订单、工单、批次共用的查询：把数据库的行转成页面要的样子（带上产品编码名称、工单号、批次 × 工单）。
 */
@Component
class PlanningQueries {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final MaterialCatalog materials;
    private final ProductDefinitions definitions;
    private final List<ProductionActivity> activities;

    PlanningQueries(JdbcClient jdbc, JsonMapper json, MaterialCatalog materials, ProductDefinitions definitions,
                      List<ProductionActivity> activities) {
        this.jdbc = jdbc;
        this.json = json;
        this.materials = materials;
        this.definitions = definitions;
        this.activities = activities;
    }

    JdbcClient jdbc() {
        return jdbc;
    }

    List<ProductionActivity> activities() {
        return activities;
    }

    Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }

    String toJson(Object value) {
        return json.writeValueAsString(value);
    }

    // ---------- 物料 ----------

    /** 一次请求里的物料缓存 */
    final class Materials {
        private final Map<Long, MaterialInfo> cache = new HashMap<>();

        MaterialInfo get(long id) {
            return cache.computeIfAbsent(id, k -> materials.findById(k).orElse(null));
        }

        ProductRef ref(long id) {
            MaterialInfo m = get(id);
            return m == null ? new ProductRef(id, String.valueOf(id), null, null, null)
                    : new ProductRef(m.id(), m.code(), m.name(), m.spec(), m.unit());
        }
    }

    Materials materials() {
        return new Materials();
    }

    MaterialCatalog materialCatalog() {
        return materials;
    }

    ProductDefinitions definitions() {
        return definitions;
    }

    // ---------- 订单 ----------

    /** 订单表的原始一行 */
    record OrderRow(long id, String code, Long planId, long productId, BigDecimal quantity,
                    LocalDate planStart, LocalDate planEnd, Source source, BatchMode batchMode, OrderStatus status,
                    String shortReason, String releasedBy, OffsetDateTime releasedAt, String completedBy,
                    OffsetDateTime completedAt, String remark, OffsetDateTime createdAt, int version) {
    }

    static final String ORDER_COLUMNS = """
            o.id, o.code, o.plan_id, o.product_id, o.quantity, o.plan_start, o.plan_end, o.source,
            o.batch_mode, o.status, o.short_reason, o.released_by, o.released_at, o.completed_by, o.completed_at,
            o.remark, o.created_at, o.version""";

    static OrderRow orderRow(ResultSet rs, int i) throws SQLException {
        return new OrderRow(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), rs.getLong(4),
                rs.getBigDecimal(5), rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class),
                Source.valueOf(rs.getString(8)), BatchMode.valueOf(rs.getString(9)),
                OrderStatus.valueOf(rs.getString(10)), rs.getString(11), rs.getString(12),
                rs.getObject(13, OffsetDateTime.class), rs.getString(14), rs.getObject(15, OffsetDateTime.class),
                rs.getString(16), rs.getObject(17, OffsetDateTime.class), rs.getInt(18));
    }

    OrderRow order(long id) {
        return jdbc.sql("select " + ORDER_COLUMNS + " from planning.production_order o where o.id = :id and not o.deleted")
                .param("id", id).query(PlanningQueries::orderRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.order.notFound", String.valueOf(id)));
    }

    /** 加行锁读订单：状态变化前先锁住，防止两个人同时下达、完工 */
    OrderRow lockOrder(long id) {
        return jdbc.sql("select " + ORDER_COLUMNS
                        + " from planning.production_order o where o.id = :id and not o.deleted for update")
                .param("id", id).query(PlanningQueries::orderRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.order.notFound", String.valueOf(id)));
    }

    List<OrderView> orderViews(List<OrderRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(OrderRow::id).toList();
        Map<Long, Integer> woCounts = counts("select order_id, count(*) from planning.work_order "
                + "where order_id in (:ids) and not deleted group by order_id", ids);
        Map<Long, Integer> batchCounts = counts("select order_id, count(*) from planning.batch "
                + "where order_id in (:ids) and not deleted group by order_id", ids);
        Map<Long, BigDecimal> batchQty = new HashMap<>();
        jdbc.sql("""
                        select order_id, sum(quantity) from planning.batch
                        where order_id in (:ids) and not deleted and parent_id is null group by order_id""")
                .param("ids", ids)
                .query((rs, i) -> batchQty.put(rs.getLong(1), rs.getBigDecimal(2))).list();
        Map<Long, String> planCodes = new HashMap<>();
        List<Long> planIds = rows.stream().map(OrderRow::planId).filter(p -> p != null).distinct().toList();
        if (!planIds.isEmpty()) {
            jdbc.sql("select id, code from planning.plan where id in (:ids)").param("ids", planIds)
                    .query((rs, i) -> planCodes.put(rs.getLong(1), rs.getString(2))).list();
        }
        Map<Long, Long> topWorkOrders = new HashMap<>();
        jdbc.sql("""
                        select order_id, id from planning.work_order
                        where order_id in (:ids) and not deleted and parent_id is null""")
                .param("ids", ids)
                .query((rs, i) -> topWorkOrders.put(rs.getLong(1), rs.getLong(2))).list();
        Materials m = materials();
        List<OrderView> result = new ArrayList<>();
        for (OrderRow r : rows) {
            Long top = topWorkOrders.get(r.id());
            BigDecimal completed = top == null ? BigDecimal.ZERO : goodQuantity(top, null);
            result.add(new OrderView(r.id(), r.code(), r.planId(), r.planId() == null ? null : planCodes.get(r.planId()),
                    m.ref(r.productId()), r.quantity(), r.planStart(), r.planEnd(), r.source(),
                    r.batchMode(), r.status(), woCounts.getOrDefault(r.id(), 0), batchCounts.getOrDefault(r.id(), 0),
                    batchQty.getOrDefault(r.id(), BigDecimal.ZERO), completed, r.shortReason(), r.releasedBy(),
                    r.releasedAt(), r.completedBy(), r.completedAt(), r.remark(), r.createdAt(), r.version()));
        }
        return result;
    }

    /** 工单的合格产出：问所有实现了 ProductionActivity 的模块，加起来 */
    BigDecimal goodQuantity(long workOrderId, Long batchId) {
        BigDecimal total = BigDecimal.ZERO;
        for (ProductionActivity a : activities) {
            total = total.add(a.goodQuantity(workOrderId, batchId));
        }
        return total;
    }

    private Map<Long, Integer> counts(String sql, Collection<Long> ids) {
        Map<Long, Integer> result = new HashMap<>();
        jdbc.sql(sql).param("ids", ids).query((rs, i) -> result.put(rs.getLong(1), rs.getInt(2))).list();
        return result;
    }

    // ---------- 工单 ----------

    record WorkOrderRow(long id, String code, Long orderId, Long parentId, int seq, int bomLevel, long materialId,
                        BigDecimal quantity, String unit, Long bomId, String bomRevision, Long routeId,
                        String routeRevision, LocalDate planStart, LocalDate planEnd, Source source,
                        BatchMode batchMode, OrderStatus status, String shortReason, String remark,
                        OffsetDateTime createdAt, int version) {
    }

    static final String WO_COLUMNS = """
            w.id, w.code, w.order_id, w.parent_id, w.seq, w.bom_level, w.material_id, w.quantity, w.unit, w.bom_id,
            w.bom_revision, w.route_id, w.route_revision, w.plan_start, w.plan_end, w.source, w.batch_mode, w.status,
            w.short_reason, w.remark, w.created_at, w.version""";

    static WorkOrderRow workOrderRow(ResultSet rs, int i) throws SQLException {
        return new WorkOrderRow(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), (Long) rs.getObject(4),
                rs.getInt(5), rs.getInt(6), rs.getLong(7), rs.getBigDecimal(8), rs.getString(9),
                (Long) rs.getObject(10), rs.getString(11), (Long) rs.getObject(12), rs.getString(13),
                rs.getObject(14, LocalDate.class), rs.getObject(15, LocalDate.class), Source.valueOf(rs.getString(16)),
                BatchMode.valueOf(rs.getString(17)), OrderStatus.valueOf(rs.getString(18)), rs.getString(19),
                rs.getString(20), rs.getObject(21, OffsetDateTime.class), rs.getInt(22));
    }

    WorkOrderRow workOrder(long id) {
        return jdbc.sql("select " + WO_COLUMNS + " from planning.work_order w where w.id = :id and not w.deleted")
                .param("id", id).query(PlanningQueries::workOrderRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.workOrder.notFound", String.valueOf(id)));
    }

    WorkOrderRow lockWorkOrder(long id) {
        return jdbc.sql("select " + WO_COLUMNS
                        + " from planning.work_order w where w.id = :id and not w.deleted for update")
                .param("id", id).query(PlanningQueries::workOrderRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.workOrder.notFound", String.valueOf(id)));
    }

    List<WorkOrderRow> workOrdersOf(long orderId) {
        return jdbc.sql("select " + WO_COLUMNS + " from planning.work_order w "
                        + "where w.order_id = :id and not w.deleted order by w.seq")
                .param("id", orderId).query(PlanningQueries::workOrderRow).list();
    }

    List<WorkOrderView> workOrderViews(List<WorkOrderRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(WorkOrderRow::id).toList();
        Map<Long, Integer> batchCounts = counts("""
                select bw.work_order_id, count(*) from planning.batch_work_order bw
                join planning.batch b on b.id = bw.batch_id and not b.deleted
                where bw.work_order_id in (:ids) group by bw.work_order_id""", ids);
        Map<Long, String> orderCodes = new HashMap<>();
        List<Long> orderIds = rows.stream().map(WorkOrderRow::orderId).filter(o -> o != null).distinct().toList();
        if (!orderIds.isEmpty()) {
            jdbc.sql("select id, code from planning.production_order where id in (:ids)").param("ids", orderIds)
                    .query((rs, i) -> orderCodes.put(rs.getLong(1), rs.getString(2))).list();
        }
        Map<Long, Map<String, String>> routeNames = new HashMap<>();
        Materials m = materials();
        return rows.stream().map(r -> new WorkOrderView(r.id(), r.code(), r.orderId(),
                        r.orderId() == null ? null : orderCodes.get(r.orderId()), r.parentId(), r.seq(), r.bomLevel(),
                        m.ref(r.materialId()), r.quantity(), r.unit(), r.bomRevision(), r.routeRevision(),
                        r.routeId() == null ? Map.of() : routeNames.computeIfAbsent(r.routeId(),
                                k -> definitions.route(k).map(ProductDefinitions.RouteDefinition::names)
                                        .orElse(Map.of())),
                        r.planStart(), r.planEnd(), r.source(), r.batchMode(), r.status(),
                        batchCounts.getOrDefault(r.id(), 0), r.shortReason(), r.remark(), r.createdAt(), r.version()))
                .toList();
    }

    // ---------- 批次 ----------

    record BatchRow(long id, String code, Long orderId, Long parentId, Long startOperationId, BigDecimal quantity,
                    LocalDate planStart, LocalDate planEnd, BatchStatus status, SplitReason splitReason,
                    String deviation, OffsetDateTime startedAt, String releasedBy, OffsetDateTime releasedAt,
                    String completedBy, OffsetDateTime completedAt, String remark, int version) {
    }

    static final String BATCH_COLUMNS = """
            b.id, b.code, b.order_id, b.parent_id, b.start_operation_id, b.quantity, b.plan_start, b.plan_end,
            b.status, b.split_reason, b.deviation, b.started_at, b.released_by, b.released_at, b.completed_by,
            b.completed_at, b.remark, b.version""";

    static BatchRow batchRow(ResultSet rs, int i) throws SQLException {
        String reason = rs.getString(10);
        return new BatchRow(rs.getLong(1), rs.getString(2), (Long) rs.getObject(3), (Long) rs.getObject(4),
                (Long) rs.getObject(5), rs.getBigDecimal(6), rs.getObject(7, LocalDate.class),
                rs.getObject(8, LocalDate.class), BatchStatus.valueOf(rs.getString(9)),
                reason == null ? null : SplitReason.valueOf(reason), rs.getString(11),
                rs.getObject(12, OffsetDateTime.class), rs.getString(13), rs.getObject(14, OffsetDateTime.class),
                rs.getString(15), rs.getObject(16, OffsetDateTime.class), rs.getString(17), rs.getInt(18));
    }

    BatchRow batch(long id) {
        return jdbc.sql("select " + BATCH_COLUMNS + " from planning.batch b where b.id = :id and not b.deleted")
                .param("id", id).query(PlanningQueries::batchRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.batch.notFound", String.valueOf(id)));
    }

    BatchRow lockBatch(long id) {
        return jdbc.sql("select " + BATCH_COLUMNS + " from planning.batch b where b.id = :id and not b.deleted for update")
                .param("id", id).query(PlanningQueries::batchRow).optional()
                .orElseThrow(() -> BusinessException.notFound("planning.batch.notFound", String.valueOf(id)));
    }

    /** 订单的全部批次，或者不属于订单的工单的全部批次 */
    List<BatchRow> batchesOf(Long orderId, Long workOrderId) {
        if (orderId != null) {
            return jdbc.sql("select " + BATCH_COLUMNS + " from planning.batch b "
                            + "where b.order_id = :id and not b.deleted order by b.code")
                    .param("id", orderId).query(PlanningQueries::batchRow).list();
        }
        return jdbc.sql("select " + BATCH_COLUMNS + " from planning.batch b where not b.deleted and b.order_id is null "
                        + "and exists (select 1 from planning.batch_work_order bw where bw.batch_id = b.id "
                        + "and bw.work_order_id = :wo) order by b.code")
                .param("wo", workOrderId).query(PlanningQueries::batchRow).list();
    }

    /** 不属于订单的批次所属的工单 */
    Optional<Long> standaloneWorkOrderOf(long batchId) {
        return jdbc.sql("select work_order_id from planning.batch_work_order where batch_id = :id limit 1")
                .param("id", batchId).query(Long.class).optional();
    }

    List<BatchView> batchViews(List<BatchRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(BatchRow::id).toList();
        Map<Long, List<BatchWorkOrderView>> bwo = new HashMap<>();
        Materials m = materials();
        jdbc.sql("""
                        select bw.batch_id, w.id, w.code, w.material_id, w.bom_level, bw.quantity, w.unit
                        from planning.batch_work_order bw join planning.work_order w on w.id = bw.work_order_id
                        where bw.batch_id in (:ids) order by bw.batch_id, w.seq""")
                .param("ids", ids)
                .query((rs, i) -> bwo.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new BatchWorkOrderView(rs.getLong(2), rs.getString(3), m.ref(rs.getLong(4)),
                                rs.getInt(5), rs.getBigDecimal(6), rs.getString(7))))
                .list();
        Map<Long, List<MaterialChangeView>> changes = new HashMap<>();
        jdbc.sql("""
                        select batch_id, operation_id, from_material_id, to_material_id, remark
                        from planning.batch_material_change where batch_id in (:ids) order by id""")
                .param("ids", ids)
                .query((rs, i) -> {
                    Long from = (Long) rs.getObject(3);
                    return changes.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                            .add(new MaterialChangeView(null, from, from == null ? null : m.ref(from).code(),
                                    rs.getLong(4), m.ref(rs.getLong(4)).code(), rs.getString(5)));
                })
                .list();
        Map<Long, OrderRow> orders = new HashMap<>();
        Map<Long, String> codes = new HashMap<>();
        List<Long> parentIds = rows.stream().map(BatchRow::parentId).filter(p -> p != null).distinct().toList();
        if (!parentIds.isEmpty()) {
            jdbc.sql("select id, code from planning.batch where id in (:ids)").param("ids", parentIds)
                    .query((rs, i) -> codes.put(rs.getLong(1), rs.getString(2))).list();
        }
        Map<Long, String[]> operations = new HashMap<>();
        List<Long> opIds = rows.stream().map(BatchRow::startOperationId).filter(p -> p != null).distinct().toList();
        if (!opIds.isEmpty()) {
            jdbc.sql("""
                            select distinct on (operation_id) operation_id, operation_code, operation_names::text
                            from planning.work_order_step where operation_id in (:ids)""")
                    .param("ids", opIds)
                    .query((rs, i) -> operations.put(rs.getLong(1), new String[] {rs.getString(2), rs.getString(3)}))
                    .list();
        }
        List<BatchView> result = new ArrayList<>();
        for (BatchRow r : rows) {
            ProductRef product;
            String unit;
            String orderCode = null;
            if (r.orderId() != null) {
                OrderRow o = orders.computeIfAbsent(r.orderId(), this::order);
                product = m.ref(o.productId());
                unit = product.unit();
                orderCode = o.code();
            } else {
                List<BatchWorkOrderView> list = bwo.getOrDefault(r.id(), List.of());
                product = list.isEmpty() ? null : list.getFirst().material();
                unit = list.isEmpty() ? null : list.getFirst().unit();
            }
            String[] op = r.startOperationId() == null ? null : operations.get(r.startOperationId());
            result.add(new BatchView(r.id(), r.code(), r.orderId(), orderCode, r.parentId(),
                    r.parentId() == null ? null : codes.get(r.parentId()), product, r.quantity(), unit, r.planStart(),
                    r.planEnd(), r.status(), r.splitReason(), op == null ? null : op[0],
                    op == null ? Map.of() : names(op[1]), r.deviation(), changes.getOrDefault(r.id(), List.of()),
                    bwo.getOrDefault(r.id(), List.of()), r.startedAt(), r.releasedBy(), r.releasedAt(),
                    r.completedBy(), r.completedAt(), r.remark(), r.version()));
        }
        return result;
    }
}
