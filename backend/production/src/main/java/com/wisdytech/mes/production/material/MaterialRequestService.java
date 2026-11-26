package com.wisdytech.mes.production.material;

import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.inventory.StockPosting.LotSpec;
import com.wisdytech.mes.inventory.StockPosting.Movement;
import com.wisdytech.mes.inventory.StockPosting.Posted;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.inventory.StockQueries.StockSearch;
import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.inventory.Warehouses;
import com.wisdytech.mes.inventory.Warehouses.WarehouseView;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.planning.WorkOrderMaterials;
import com.wisdytech.mes.planning.WorkOrderMaterials.MaterialNeed;
import com.wisdytech.mes.planning.WorkOrderMaterials.WorkOrderInfo;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.production.activation.ProductionDeclarations;
import com.wisdytech.mes.production.material.MaterialDtos.PlanLine;
import com.wisdytech.mes.production.material.MaterialDtos.ReceiptView;
import com.wisdytech.mes.production.material.MaterialDtos.ReceiveEntry;
import com.wisdytech.mes.production.material.MaterialDtos.ReceiveRequest;
import com.wisdytech.mes.production.material.MaterialDtos.RequestDetail;
import com.wisdytech.mes.production.material.MaterialDtos.RequestLineInput;
import com.wisdytech.mes.production.material.MaterialDtos.RequestLineView;
import com.wisdytech.mes.production.material.MaterialDtos.RequestSearch;
import com.wisdytech.mes.production.material.MaterialDtos.RequestStatus;
import com.wisdytech.mes.production.material.MaterialDtos.RequestType;
import com.wisdytech.mes.production.material.MaterialDtos.RequestView;
import com.wisdytech.mes.production.material.MaterialDtos.SaveRequest;
import com.wisdytech.mes.production.material.MaterialDtos.WarehouseOption;
import com.wisdytech.mes.production.material.MaterialDtos.WorkOrderOption;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 线边物料单的业务规则（2026-11-26 决策）：
 * <ul>
 *   <li>领料、补料：选工单（已下达、生产中）和线边库（启用、至少绑了一道工序）；物料只能是工单 BOM 里
 *       这个线边库服务的工序要用的（由下层工单生产的半成品不算）。数量都换算成物料的基本单位；</li>
 *   <li>还能领 = 需求 − 已领。已领 = 同一工单、同一线边库其他没作废的领料和补料单（草稿、已提交按申请数，
 *       已关闭按实收数）。退料不加回去（退回去的料要再领，走补料）。<b>领料</b>不能超过还能领的；
 *       <b>补料</b>不限数量，但必须选补料原因；</li>
 *   <li>不需要审批：提交后线边"收料确认"（仓储模块做好后由仓储发料自动生成），每行可以收多个批次，
 *       收满了单据自动关闭，也可以手动关闭（一点都没收的关闭 = 作废）；</li>
 *   <li>退料：从线边库存选批次，不能超过结存；必须选退料原因；提交时马上从线边库存扣掉（仓储接收以后做）；</li>
 *   <li>只有草稿能改、能删；线边库存不按工单隔离（同一个线边库里同一批次大家共用）。</li>
 * </ul>
 */
@Service
class MaterialRequestService {

    static final String ENTITY = "production.materialRequest";
    static final String DOC_TYPE = "MATERIAL_REQUEST";
    private static final String COLUMNS = """
            id, code, type, status, warehouse_id, warehouse_code, work_order_id, work_order_code, reason_code, remark,
            submitted_by, submitted_at, closed_by, closed_at, version, created_by, created_at, updated_by, updated_at""";

    private final JdbcClient jdbc;
    private final Warehouses warehouses;
    private final StockPosting posting;
    private final StockQueries stock;
    private final WorkOrderMaterials workOrders;
    private final MaterialCatalog materials;
    private final CodeGenerator codes;
    private final Dictionaries dictionaries;
    private final AuditLog audit;

    MaterialRequestService(JdbcClient jdbc, Warehouses warehouses, StockPosting posting, StockQueries stock,
                           WorkOrderMaterials workOrders, MaterialCatalog materials, CodeGenerator codes,
                           Dictionaries dictionaries, AuditLog audit) {
        this.jdbc = jdbc;
        this.warehouses = warehouses;
        this.posting = posting;
        this.stock = stock;
        this.workOrders = workOrders;
        this.materials = materials;
        this.codes = codes;
        this.dictionaries = dictionaries;
        this.audit = audit;
    }

    private record Row(long id, String code, RequestType type, RequestStatus status, long warehouseId,
                       String warehouseCode, Long workOrderId, String workOrderCode, String reasonCode, String remark,
                       String submittedBy, OffsetDateTime submittedAt, String closedBy, OffsetDateTime closedAt,
                       int version, String createdBy, OffsetDateTime createdAt, String updatedBy,
                       OffsetDateTime updatedAt) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), RequestType.valueOf(rs.getString(3)),
                RequestStatus.valueOf(rs.getString(4)), rs.getLong(5), rs.getString(6), (Long) rs.getObject(7),
                rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11),
                rs.getObject(12, OffsetDateTime.class), rs.getString(13), rs.getObject(14, OffsetDateTime.class),
                rs.getInt(15), rs.getString(16), rs.getObject(17, OffsetDateTime.class), rs.getString(18),
                rs.getObject(19, OffsetDateTime.class));
    }

    /** 校验后的一行 */
    private record Line(long materialId, String materialCode, String materialName, String unit, BigDecimal planQty,
                        BigDecimal quantity, Long lotId, String lotNo) {
    }

    // ---------- 选项 ----------

    @Transactional(readOnly = true)
    List<WarehouseOption> warehouseOptions() {
        return warehouses.list(WarehouseKind.LINE_SIDE).stream().filter(w -> w.status().isReferenceable())
                .map(w -> new WarehouseOption(w.id(), w.code(), w.name())).toList();
    }

    @Transactional(readOnly = true)
    List<WorkOrderOption> workOrderOptions(String keyword, Long warehouseId) {
        Map<Long, Optional<MaterialInfo>> cache = new HashMap<>();
        List<Long> lineIds = warehouseId == null ? List.of()
                : warehouses.find(warehouseId).map(WarehouseView::lineIds).orElse(List.of());
        return workOrders.searchOpen(keyword, lineIds, 50).stream().map(w -> {
            Optional<MaterialInfo> m = cache.computeIfAbsent(w.materialId(), materials::findById);
            return new WorkOrderOption(w.id(), w.code(), w.status(), w.materialId(),
                    m.map(MaterialInfo::code).orElse(null), m.map(MaterialInfo::name).orElse(null), w.quantity(),
                    w.unit());
        }).toList();
    }

    /** 退料时可以选的批次：线边库里结存大于 0 的 */
    @Transactional(readOnly = true)
    PageResult<StockRow> returnCandidates(long warehouseId, String keyword, Integer page, Integer size) {
        return stock.search(new StockSearch(WarehouseKind.LINE_SIDE, warehouseId, keyword, false, page, size));
    }

    /**
     * 工单在这个线边库的物料计划。
     *
     * @param excludeRequestId 编辑已有单据时排除它自己
     */
    @Transactional(readOnly = true)
    List<PlanLine> plan(long workOrderId, long warehouseId, Long excludeRequestId) {
        WarehouseView w = lineWarehouse(warehouseId);
        WorkOrderInfo wo = workOrder(workOrderId);
        return planLines(wo, w, excludeRequestId);
    }

    private List<PlanLine> planLines(WorkOrderInfo wo, WarehouseView w, Long excludeRequestId) {
        if (w.operationIds().isEmpty()) {
            throw new BusinessException("production.request.warehouseNoOperation", w.code());
        }
        Set<Long> ops = new HashSet<>(w.operationIds());
        Map<Long, BigDecimal> required = new LinkedHashMap<>();
        Map<Long, MaterialInfo> info = new HashMap<>();
        for (MaterialNeed n : workOrders.needs(wo.id())) {
            if (n.operationId() == null || !ops.contains(n.operationId()) || n.requiredQuantity() == null) {
                continue;
            }
            MaterialInfo m = info.computeIfAbsent(n.materialId(), id -> materials.findById(id).orElseThrow(
                    () -> BusinessException.notFound("production.request.materialNotFound", n.materialCode())));
            BigDecimal base = m.unit().equals(n.unit()) ? n.requiredQuantity()
                    : materials.toBaseQuantity(m.code(), n.requiredQuantity(), n.unit());
            required.merge(n.materialId(), base, BigDecimal::add);
        }
        Map<Long, BigDecimal> issued = new HashMap<>();
        jdbc.sql("""
                        select l.material_id,
                            sum(case when r.status = 'CLOSED' then l.received_qty else l.request_qty end)
                        from production.material_request r
                        join production.material_request_line l on l.request_id = r.id
                        where r.work_order_id = :wo and r.warehouse_id = :w and r.type in ('PICK', 'SUPPLEMENT')
                          and r.status <> 'CANCELLED' and (cast(:self as bigint) is null or r.id <> :self)
                        group by l.material_id""")
                .param("wo", wo.id()).param("w", w.id()).param("self", excludeRequestId)
                .query((rs, i) -> issued.put(rs.getLong(1), rs.getBigDecimal(2))).list();
        List<PlanLine> result = new ArrayList<>();
        required.forEach((materialId, req) -> {
            MaterialInfo m = info.get(materialId);
            BigDecimal done = issued.getOrDefault(materialId, BigDecimal.ZERO);
            BigDecimal remaining = req.subtract(done).max(BigDecimal.ZERO);
            result.add(new PlanLine(materialId, m.code(), m.name(), m.unit(), req, done, remaining));
        });
        return result;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<RequestView> search(RequestSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        String k = StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null;
        String where = " " + """
                 where (cast(:type as text) is null or type = :type)
                   and (cast(:status as text) is null or status = :status)
                   and (cast(:w as bigint) is null or warehouse_id = :w)
                   and (cast(:k as text) is null or upper(code) like :k or upper(coalesce(work_order_code, '')) like :k)""";
        Map<String, Object> params = new HashMap<>();
        params.put("type", s.type() == null ? null : s.type().name());
        params.put("status", s.status() == null ? null : s.status().name());
        params.put("w", s.warehouseId());
        params.put("k", k);
        long total = jdbc.sql("select count(*) from production.material_request" + where)
                .params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from production.material_request" + where
                        + " order by created_at desc, id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(MaterialRequestService::row).list();
        Map<Long, Optional<WarehouseView>> cache = new HashMap<>();
        return new PageResult<>(rows.stream().map(r -> view(r, cache)).toList(), total, page, size);
    }

    @Transactional(readOnly = true)
    RequestDetail get(long id) {
        Row r = load(id);
        List<RequestLineView> lines = jdbc.sql("""
                        select id, line_no, material_id, material_code, material_name, unit, plan_qty, request_qty,
                            received_qty, lot_id, lot_no
                        from production.material_request_line where request_id = :id order by line_no""")
                .param("id", id)
                .query((rs, i) -> new RequestLineView(rs.getLong(1), rs.getInt(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8),
                        rs.getBigDecimal(9), (Long) rs.getObject(10), rs.getString(11)))
                .list();
        List<ReceiptView> receipts = jdbc.sql("""
                        select c.id, c.line_id, l.material_code, c.lot_no, c.qty, c.created_by, c.created_at
                        from production.material_receipt c
                        join production.material_request_line l on l.id = c.line_id
                        where c.request_id = :id order by c.created_at, c.id""")
                .param("id", id)
                .query((rs, i) -> new ReceiptView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getBigDecimal(5), rs.getString(6), rs.getObject(7, OffsetDateTime.class)))
                .list();
        return new RequestDetail(view(r, new HashMap<>()), lines, receipts);
    }

    private RequestView view(Row r, Map<Long, Optional<WarehouseView>> cache) {
        Optional<WarehouseView> w = cache.computeIfAbsent(r.warehouseId(), warehouses::find);
        String reasonLabel = r.reasonCode() == null ? null : dictionaries.label(reasonDict(r.type()), r.reasonCode());
        return new RequestView(r.id(), r.code(), r.type(), r.status(), r.warehouseId(), r.warehouseCode(),
                w.map(WarehouseView::name).orElse(null), r.workOrderId(), r.workOrderCode(), r.reasonCode(),
                reasonLabel, r.remark(), r.submittedBy(), r.submittedAt(), r.closedBy(), r.closedAt(), r.version(),
                r.createdBy(), r.createdAt(), r.updatedBy(), r.updatedAt());
    }

    // ---------- 草稿 ----------

    @Transactional
    RequestDetail create(SaveRequest in) {
        WarehouseView w = lineWarehouse(in.warehouseId());
        WorkOrderInfo wo = in.type() == RequestType.RETURN ? null : workOrder(required(in.workOrderId()));
        List<Line> lines = validate(in.type(), w, wo, in.lines(), null);
        String reason = reason(in.type(), in.reasonCode());
        String code = codes.next(ProductionDeclarations.REQUEST_NO);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into production.material_request (code, type, status, warehouse_id, warehouse_code,
                            work_order_id, work_order_code, reason_code, remark, created_by, created_at, updated_by,
                            updated_at)
                        values (:code, :type, 'DRAFT', :w, :wc, :wo, :woc, :reason, :remark, :u, now(), :u, now())
                        returning id""")
                .param("code", code).param("type", in.type().name()).param("w", w.id()).param("wc", w.code())
                .param("wo", wo == null ? null : wo.id()).param("woc", wo == null ? null : wo.code())
                .param("reason", reason).param("remark", text(in.remark())).param("u", user)
                .query(Long.class).single();
        saveLines(id, lines);
        RequestDetail created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", created));
        return created;
    }

    @Transactional
    RequestDetail update(long id, SaveRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        requireDraft(r);
        if (in.type() != r.type()) {
            throw new BusinessException("production.request.typeLocked");
        }
        RequestDetail before = get(id);
        WarehouseView w = lineWarehouse(in.warehouseId());
        WorkOrderInfo wo = in.type() == RequestType.RETURN ? null : workOrder(required(in.workOrderId()));
        List<Line> lines = validate(in.type(), w, wo, in.lines(), id);
        String reason = reason(in.type(), in.reasonCode());
        int updated = jdbc.sql("""
                        update production.material_request set warehouse_id = :w, warehouse_code = :wc,
                            work_order_id = :wo, work_order_code = :woc, reason_code = :reason, remark = :remark,
                            version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("w", w.id()).param("wc", w.code()).param("wo", wo == null ? null : wo.id())
                .param("woc", wo == null ? null : wo.code()).param("reason", reason)
                .param("remark", text(in.remark())).param("u", CurrentUser.username()).param("id", id)
                .param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        jdbc.sql("delete from production.material_request_line where request_id = :id").param("id", id).update();
        saveLines(id, lines);
        RequestDetail after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Row r = load(id);
        requireDraft(r);
        RequestDetail before = get(id);
        jdbc.sql("delete from production.material_request where id = :id").param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, r.code(), Map.of("before", before));
    }

    // ---------- 提交、收料、关闭 ----------

    /** 提交：再校验一遍（数量、结存可能变了）；退料提交时马上扣线边库存并关闭 */
    @Transactional
    RequestDetail submit(long id, int version) {
        Row r = load(id);
        checkVersion(r, version);
        requireDraft(r);
        if (r.type() != RequestType.PICK && r.reasonCode() == null) {
            throw new BusinessException("production.request.reasonRequired");
        }
        WarehouseView w = lineWarehouse(r.warehouseId());
        WorkOrderInfo wo = r.type() == RequestType.RETURN ? null : workOrder(r.workOrderId());
        List<RequestLineView> current = get(id).lines();
        List<RequestLineInput> inputs = current.stream()
                .map(l -> new RequestLineInput(l.materialId(), l.lotId(), l.requestQty())).toList();
        validate(r.type(), w, wo, inputs, id);
        String user = CurrentUser.username();
        if (r.type() == RequestType.RETURN) {
            List<Movement> movements = current.stream()
                    .map(l -> new Movement(MovementType.RETURN_FROM_LINE, w.id(), l.lotId(), null,
                            l.requestQty().negate(), new DocRef(DOC_TYPE, id, r.code(), l.id()), r.reasonCode(),
                            r.remark()))
                    .toList();
            posting.post(movements);
            jdbc.sql("""
                            update production.material_request set status = 'CLOSED', submitted_by = :u,
                                submitted_at = now(), closed_by = :u, closed_at = now(), version = version + 1,
                                updated_by = :u, updated_at = now() where id = :id""")
                    .param("u", user).param("id", id).update();
        } else {
            jdbc.sql("""
                            update production.material_request set status = 'SUBMITTED', submitted_by = :u,
                                submitted_at = now(), version = version + 1, updated_by = :u, updated_at = now()
                            where id = :id""")
                    .param("u", user).param("id", id).update();
        }
        RequestDetail after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(),
                Map.of("action", "submit", "after", Map.of("status", after.request().status())));
        return after;
    }

    /** 线边收料确认：每行可以收多个批次，不能超过申请数；收满了自动关闭 */
    @Transactional
    RequestDetail receive(long id, ReceiveRequest in) {
        Row r = load(id);
        checkVersion(r, in.version());
        if (r.type() == RequestType.RETURN || r.status() != RequestStatus.SUBMITTED) {
            throw new BusinessException("production.request.notReceivable", r.code());
        }
        Map<Long, RequestLineView> lines = new HashMap<>();
        get(id).lines().forEach(l -> lines.put(l.id(), l));
        Map<Long, BigDecimal> adding = new HashMap<>();
        for (ReceiveEntry e : in.entries()) {
            RequestLineView l = lines.get(e.lineId());
            if (l == null) {
                throw BusinessException.notFound("production.request.lineNotFound", String.valueOf(e.lineId()));
            }
            adding.merge(l.id(), e.quantity(), BigDecimal::add);
        }
        adding.forEach((lineId, qty) -> {
            RequestLineView l = lines.get(lineId);
            BigDecimal open = l.requestQty().subtract(l.receivedQty());
            if (qty.compareTo(open) > 0) {
                throw new BusinessException("production.request.overReceive", l.materialCode(),
                        open.stripTrailingZeros().toPlainString());
            }
        });
        List<Movement> movements = in.entries().stream()
                .map(e -> {
                    RequestLineView l = lines.get(e.lineId());
                    return new Movement(MovementType.RECEIPT_TO_LINE, r.warehouseId(), null,
                            new LotSpec(l.materialId(), e.lotNo(), e.supplierLot(), e.mfgDate(), e.expiryDate()),
                            e.quantity(), new DocRef(DOC_TYPE, id, r.code(), l.id()), null, null);
                })
                .toList();
        List<Posted> posted = posting.post(movements);
        String user = CurrentUser.username();
        for (int i = 0; i < posted.size(); i++) {
            ReceiveEntry e = in.entries().get(i);
            Posted p = posted.get(i);
            jdbc.sql("""
                            insert into production.material_receipt (request_id, line_id, lot_id, lot_no, qty,
                                movement_id, created_by, created_at)
                            values (:r, :l, :lot, :no, :q, :m, :u, now())""")
                    .param("r", id).param("l", e.lineId()).param("lot", p.lotId()).param("no", p.lotNo())
                    .param("q", e.quantity()).param("m", p.movementId()).param("u", user).update();
        }
        adding.forEach((lineId, qty) -> jdbc.sql("""
                        update production.material_request_line set received_qty = received_qty + :q where id = :id""")
                .param("q", qty).param("id", lineId).update());
        boolean complete = jdbc.sql("""
                        select not exists (select 1 from production.material_request_line
                        where request_id = :id and received_qty < request_qty)""")
                .param("id", id).query(Boolean.class).single();
        jdbc.sql("""
                        update production.material_request set status = :s, closed_by = :cb, closed_at = :ca,
                            version = version + 1, updated_by = :u, updated_at = now() where id = :id""")
                .param("s", complete ? "CLOSED" : "SUBMITTED").param("cb", complete ? user : null)
                .param("ca", complete ? OffsetDateTime.now() : null).param("u", user).param("id", id).update();
        RequestDetail after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("action", "receive", "entries", in.entries()));
        return after;
    }

    /** 手动关闭已提交的领料、补料单：收过料的算关闭，一点都没收的算作废 */
    @Transactional
    RequestDetail close(long id, int version) {
        Row r = load(id);
        checkVersion(r, version);
        if (r.status() != RequestStatus.SUBMITTED) {
            throw new BusinessException("production.request.notClosable", r.code());
        }
        boolean received = jdbc.sql("""
                        select exists (select 1 from production.material_request_line
                        where request_id = :id and received_qty > 0)""")
                .param("id", id).query(Boolean.class).single();
        String status = received ? "CLOSED" : "CANCELLED";
        String user = CurrentUser.username();
        jdbc.sql("""
                        update production.material_request set status = :s, closed_by = :u, closed_at = now(),
                            version = version + 1, updated_by = :u, updated_at = now() where id = :id""")
                .param("s", status).param("u", user).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("action", "close", "status", status));
        return get(id);
    }

    // ---------- 校验 ----------

    private List<Line> validate(RequestType type, WarehouseView w, WorkOrderInfo wo, List<RequestLineInput> inputs,
                                Long self) {
        List<Line> lines = new ArrayList<>();
        if (type == RequestType.RETURN) {
            Set<Long> seen = new HashSet<>();
            for (RequestLineInput in : inputs) {
                if (in.lotId() == null) {
                    throw new BusinessException("production.request.lotRequired");
                }
                if (!seen.add(in.lotId())) {
                    throw new BusinessException("production.request.lotDuplicated");
                }
                StockRow s = stock.find(w.id(), in.lotId()).orElseThrow(
                        () -> new BusinessException("production.request.notInStock", String.valueOf(in.lotId()),
                                w.code()));
                if (in.quantity().compareTo(s.qty()) > 0) {
                    throw new BusinessException("production.request.overStock", s.lotNo(),
                            s.qty().stripTrailingZeros().toPlainString());
                }
                lines.add(new Line(s.materialId(), s.materialCode(), s.materialName(), s.unit(), null, in.quantity(),
                        s.lotId(), s.lotNo()));
            }
            return lines;
        }
        Map<Long, PlanLine> plan = new HashMap<>();
        planLines(wo, w, self).forEach(p -> plan.put(p.materialId(), p));
        Set<Long> seen = new HashSet<>();
        for (RequestLineInput in : inputs) {
            if (in.materialId() == null) {
                throw new BusinessException("production.request.materialRequired");
            }
            if (!seen.add(in.materialId())) {
                throw new BusinessException("production.request.materialDuplicated");
            }
            PlanLine p = plan.get(in.materialId());
            if (p == null) {
                String code = materials.findById(in.materialId()).map(MaterialInfo::code)
                        .orElse(String.valueOf(in.materialId()));
                throw new BusinessException("production.request.materialNotInPlan", code, wo.code(), w.code());
            }
            if (type == RequestType.PICK && in.quantity().compareTo(p.remaining()) > 0) {
                throw new BusinessException("production.request.overRemaining", p.materialCode(),
                        p.remaining().stripTrailingZeros().toPlainString());
            }
            lines.add(new Line(p.materialId(), p.materialCode(), p.materialName(), p.unit(), p.required(),
                    in.quantity(), null, null));
        }
        return lines;
    }

    private void saveLines(long id, List<Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            jdbc.sql("""
                            insert into production.material_request_line (request_id, line_no, material_id,
                                material_code, material_name, unit, plan_qty, request_qty, lot_id, lot_no)
                            values (:r, :n, :m, :mc, :mn, :u, :p, :q, :lot, :lotNo)""")
                    .param("r", id).param("n", i + 1).param("m", l.materialId()).param("mc", l.materialCode())
                    .param("mn", l.materialName()).param("u", l.unit() == null ? "" : l.unit())
                    .param("p", l.planQty()).param("q", l.quantity()).param("lot", l.lotId())
                    .param("lotNo", l.lotNo()).update();
        }
    }

    private WarehouseView lineWarehouse(Long id) {
        WarehouseView w = warehouses.find(required(id)).orElseThrow(
                () -> BusinessException.notFound("production.request.warehouseNotFound", String.valueOf(id)));
        if (w.kind() != WarehouseKind.LINE_SIDE || !w.status().isReferenceable()) {
            throw new BusinessException("production.request.warehouseNotActive", w.code());
        }
        return w;
    }

    private WorkOrderInfo workOrder(long id) {
        WorkOrderInfo wo = workOrders.find(id).orElseThrow(
                () -> BusinessException.notFound("production.request.workOrderNotFound", String.valueOf(id)));
        if (!wo.isOpen()) {
            throw new BusinessException("production.request.workOrderNotOpen", wo.code());
        }
        return wo;
    }

    private String reason(RequestType type, String code) {
        if (type == RequestType.PICK || !StringUtils.hasText(code)) {
            return null;
        }
        String c = code.strip();
        if (!dictionaries.isReferenceable(reasonDict(type), c)) {
            throw new BusinessException("production.request.reasonInvalid", c);
        }
        return c;
    }

    private static String reasonDict(RequestType type) {
        return type == RequestType.RETURN ? ProductionDeclarations.RETURN_REASON
                : ProductionDeclarations.SUPPLEMENT_REASON;
    }

    private Row load(long id) {
        return jdbc.sql("select " + COLUMNS + " from production.material_request where id = :id")
                .param("id", id).query(MaterialRequestService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("production.request.notFound", String.valueOf(id)));
    }

    private static void checkVersion(Row r, Integer version) {
        if (version == null || r.version() != version) {
            throw BusinessException.staleVersion();
        }
    }

    private static void requireDraft(Row r) {
        if (r.status() != RequestStatus.DRAFT) {
            throw new BusinessException("production.request.notDraft", r.code());
        }
    }

    private static long required(Long id) {
        if (id == null) {
            throw new BusinessException("production.request.workOrderRequired");
        }
        return id;
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
