package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.inventory.StockPosting.Movement;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.LotInfo;
import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.inventory.WarehouseKind;
import com.wisdytech.mes.inventory.Warehouses;
import com.wisdytech.mes.inventory.Warehouses.WarehouseView;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.EquipmentDirectory.Placement;
import com.wisdytech.mes.masterdata.FeedingPointDirectory;
import com.wisdytech.mes.masterdata.FeedingPointDirectory.FeedingPoint;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.planning.WorkOrderMaterials;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.production.EquipmentActivations;
import com.wisdytech.mes.production.EquipmentActivations.ActiveBatch;
import com.wisdytech.mes.production.activation.ProductionDeclarations;
import com.wisdytech.mes.production.feeding.FeedCheckService.Failure;
import com.wisdytech.mes.production.feeding.FeedCheckService.Where;
import com.wisdytech.mes.production.feeding.FeedingDtos.AdjustMode;
import com.wisdytech.mes.production.feeding.FeedingDtos.AdjustRequest;
import com.wisdytech.mes.production.feeding.FeedingDtos.AdjustmentView;
import com.wisdytech.mes.production.feeding.FeedingDtos.AllowedView;
import com.wisdytech.mes.production.feeding.FeedingDtos.BatchRef;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckCode;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckLevel;
import com.wisdytech.mes.production.feeding.FeedingDtos.CheckResult;
import com.wisdytech.mes.production.feeding.FeedingDtos.EquipmentRef;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadRequest;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadResult;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadSearch;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadStatus;
import com.wisdytech.mes.production.feeding.FeedingDtos.LoadView;
import com.wisdytech.mes.production.feeding.FeedingDtos.LotCandidate;
import com.wisdytech.mes.production.feeding.FeedingDtos.PointContext;
import com.wisdytech.mes.production.feeding.FeedingDtos.UnloadRequest;
import com.wisdytech.mes.production.feeding.FeedingDtos.WarehouseRef;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 上料、下料、上料点库存调整（2026-11-26，物料与线边第 2 批）。
 * <ul>
 *   <li>上料点是库存核心里的一个库存位置（一套账）：上料 = 线边库 → 上料点；下料 = 剩余量退回线边库，
 *       "下料前的数量 − 剩余量"记为消耗（扣料方式以后再定，现在这是唯一的消耗）；</li>
 *   <li>一个上料点同一时间只有一个在用的批次；已经有料时再上料就是换料，必须填旧批次的剩余量；</li>
 *   <li>料从哪来：启用的、绑定了上料点所在产线和工序的线边库（没指定时取这个批次结存最多的那个）；</li>
 *   <li>投料校验见 {@link FeedCheckService}；每次上料记一行时间窗（{@code production.material_load}），
 *       追溯时按"这段时间这台设备的产出用了这个批次"查。</li>
 * </ul>
 */
@Service
class FeedingService {

    static final String DOC_TYPE = "MATERIAL_LOAD";
    static final String ENTITY = "production.materialLoad";
    private static final String COLUMNS = """
            id, feeding_point_id, point_code, location_id, equipment_codes, line_id, operation_id, warehouse_id,
            lot_id, lot_no, material_id, loaded_qty, current_qty, remaining_qty, consumed_qty, batch_code,
            work_order_id, status, remark, version, loaded_by, loaded_at, unloaded_by, unloaded_at""";

    private final JdbcClient jdbc;
    private final FeedingPointDirectory points;
    private final EquipmentDirectory equipmentDirectory;
    private final EquipmentActivations activations;
    private final Warehouses warehouses;
    private final StockPosting posting;
    private final StockQueries stock;
    private final MaterialCatalog materials;
    private final PlantDirectory plants;
    private final OperationCatalog operations;
    private final WorkOrderMaterials workOrders;
    private final FeedCheckService checks;
    private final Dictionaries dictionaries;
    private final AuditLog audit;
    private final JsonMapper json;

    FeedingService(JdbcClient jdbc, FeedingPointDirectory points, EquipmentDirectory equipmentDirectory,
                   EquipmentActivations activations, Warehouses warehouses, StockPosting posting, StockQueries stock,
                   MaterialCatalog materials, PlantDirectory plants, OperationCatalog operations,
                   WorkOrderMaterials workOrders, FeedCheckService checks, Dictionaries dictionaries, AuditLog audit,
                   JsonMapper json) {
        this.jdbc = jdbc;
        this.points = points;
        this.equipmentDirectory = equipmentDirectory;
        this.activations = activations;
        this.warehouses = warehouses;
        this.posting = posting;
        this.stock = stock;
        this.materials = materials;
        this.plants = plants;
        this.operations = operations;
        this.workOrders = workOrders;
        this.checks = checks;
        this.dictionaries = dictionaries;
        this.audit = audit;
        this.json = json;
    }

    // ---------- 上料点在哪 ----------

    /** 上料点推出来的位置：设备、产线、工序、设备当前激活的批次 */
    private record Resolved(FeedingPoint point, List<EquipmentRef> equipment, Long lineId, Long operationId,
                            BatchRef batch) {
    }

    private Resolved resolve(FeedingPoint p) {
        List<EquipmentRef> equipment = p.equipment().stream()
                .map(e -> new EquipmentRef(e.id(), e.code(), e.name())).toList();
        List<Placement> placements = equipment.isEmpty() ? List.of()
                : equipmentDirectory.findByIds(equipment.stream().map(EquipmentRef::id).toList()).stream()
                .flatMap(e -> e.placements().stream()).toList();
        Long lineId = p.lineId() != null ? p.lineId()
                : placements.stream().map(Placement::lineId).distinct().findFirst().orElse(null);
        Long operationId = p.operationId();
        if (operationId == null) {
            List<Long> ops = placements.stream().map(Placement::operationId).filter(Objects::nonNull).distinct()
                    .toList();
            operationId = ops.size() == 1 ? ops.getFirst() : null;
        }
        BatchRef batch = null;
        for (EquipmentRef e : equipment) {
            Optional<ActiveBatch> a = activations.current(e.id());
            if (a.isPresent()) {
                batch = new BatchRef(a.get().batchId(), a.get().batchCode(), a.get().workOrderId(), e.id(), e.code());
                break;
            }
        }
        return new Resolved(p, equipment, lineId, operationId, batch);
    }

    /** 能给这个位置供料的线边库：启用的，绑定了这条产线和这道工序（产线、工序推不出来时不按它筛） */
    private List<WarehouseView> supplyWarehouses(Long lineId, Long operationId) {
        return warehouses.list(WarehouseKind.LINE_SIDE).stream()
                .filter(w -> w.status() == DataStatus.ACTIVE)
                .filter(w -> lineId == null || w.lineIds().contains(lineId))
                .filter(w -> operationId == null || w.operationIds().contains(operationId))
                .toList();
    }

    private FeedingPoint point(String code) {
        return points.findByCode(code)
                .orElseThrow(() -> BusinessException.notFound("production.feeding.pointNotFound", code.strip()));
    }

    @Transactional(readOnly = true)
    PointContext context(String pointCode) {
        return context(resolve(point(pointCode)));
    }

    /** 给这台设备上料的上料点（工位终端用） */
    @Transactional(readOnly = true)
    List<PointContext> forEquipment(String equipmentCode) {
        EquipmentPlacement e = equipmentDirectory.searchActive(null, null, equipmentCode).stream()
                .filter(x -> x.code().equalsIgnoreCase(equipmentCode.strip())).findFirst()
                .orElseThrow(() -> BusinessException.notFound("production.feeding.equipmentNotFound",
                        equipmentCode.strip()));
        return points.forEquipment(e.id()).stream().map(p -> context(resolve(p))).toList();
    }

    private PointContext context(Resolved r) {
        FeedingPoint p = r.point();
        PlantDirectory.LineRef line = r.lineId() == null ? null : lines().get(r.lineId());
        OperationCatalog.OperationRef op = r.operationId() == null ? null : ops().get(r.operationId());
        Optional<LoadView> current = activeLoad(p.id()).map(row -> views(List.of(row)).getFirst());
        List<AllowedView> allowed = p.allowed().stream()
                .map(a -> new AllowedView(a.materialId(), a.materialCode(), a.materialName(), a.groupId(),
                        a.groupCode(), a.groupName()))
                .toList();
        List<WarehouseRef> supply = supplyWarehouses(r.lineId(), r.operationId()).stream()
                .map(w -> new WarehouseRef(w.id(), w.code(), w.name())).toList();
        return new PointContext(p.id(), p.code(), p.name(), p.kind(), p.status(), r.lineId(),
                line == null ? null : line.code(), line == null ? null : line.name(), r.operationId(),
                op == null ? p.operationCode() : op.code(), op == null ? p.operationNames() : op.names(),
                r.equipment(), r.batch(), current.orElse(null), allowed, supply);
    }

    /** 按批次号找批次和它在供料线边库里的结存 */
    @Transactional(readOnly = true)
    List<LotCandidate> lots(String pointCode, String lotNo) {
        Resolved r = resolve(point(pointCode));
        List<WarehouseView> supply = supplyWarehouses(r.lineId(), r.operationId());
        return stock.lotsByNo(lotNo).stream().map(lot -> {
            BigDecimal qty = supply.stream().map(w -> stock.find(w.id(), lot.id()).map(StockRow::qty)
                    .orElse(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
            Optional<MaterialInfo> m = materials.findById(lot.materialId());
            return new LotCandidate(lot.id(), lot.lotNo(), lot.materialId(), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null), m.map(MaterialInfo::unit).orElse(null), lot.quality(),
                    lot.expiryDate(), qty);
        }).toList();
    }

    // ---------- 上料 ----------

    @Transactional
    LoadResult load(LoadRequest in) {
        FeedingPoint p = point(in.pointCode());
        if (p.status() != DataStatus.ACTIVE) {
            throw new BusinessException("production.feeding.pointNotActive", p.code());
        }
        Resolved r = resolve(p);
        List<LotInfo> lots = stock.lotsByNo(in.lotNo()).stream()
                .filter(l -> in.materialId() == null || l.materialId() == in.materialId()).toList();
        EquipmentRef firstEquipment = r.equipment().isEmpty() ? null : r.equipment().getFirst();
        if (lots.isEmpty()) {
            List<CheckResult> results = checks.grade(List.of(new Failure(CheckCode.LOT_IN_LINE_STOCK,
                    in.lotNo().strip(), "-")));
            checks.recordSeparately(results, where(r, firstEquipment, null, in.lotNo().strip(), null));
            throw new BusinessException("production.feeding.lotNotFound", in.lotNo().strip());
        }
        if (lots.size() > 1) {
            throw new BusinessException("production.feeding.lotAmbiguous", in.lotNo().strip());
        }
        LotInfo lot = lots.getFirst();
        MaterialInfo material = materials.findById(lot.materialId()).orElseThrow(
                () -> BusinessException.notFound("production.request.materialNotFound",
                        String.valueOf(lot.materialId())));
        List<WarehouseView> supply = supplyWarehouses(r.lineId(), r.operationId());
        if (in.warehouseId() != null) {
            supply = supply.stream().filter(w -> w.id() == in.warehouseId()).toList();
            if (supply.isEmpty()) {
                throw new BusinessException("production.feeding.warehouseNotServing",
                        String.valueOf(in.warehouseId()), p.code());
            }
        }
        StockRow source = supply.stream().map(w -> stock.find(w.id(), lot.id()).orElse(null))
                .filter(s -> s != null && s.qty().signum() > 0)
                .max(Comparator.comparing(StockRow::qty)).orElse(null);
        BigDecimal qty = in.quantity() != null ? in.quantity() : source == null ? null : source.qty();

        // 校验
        List<Failure> failures = new ArrayList<>();
        if (source == null) {
            failures.add(new Failure(CheckCode.LOT_IN_LINE_STOCK, lot.lotNo(), supply.stream()
                    .map(WarehouseView::code).collect(Collectors.joining("、"))));
        } else if (qty.compareTo(source.qty()) > 0) {
            failures.add(new Failure(CheckCode.STOCK_ENOUGH, lot.lotNo(), source.warehouseCode(), plain(source.qty()),
                    plain(qty)));
        }
        if (lot.quality() == LotQuality.BLOCKED) {
            failures.add(new Failure(CheckCode.NOT_BLOCKED, lot.lotNo()));
        } else if (lot.quality() != LotQuality.RELEASED) {
            failures.add(new Failure(CheckCode.QUALITY_RELEASED, lot.lotNo(), lot.quality().name()));
        }
        if (lot.expiryDate() != null && lot.expiryDate().isBefore(LocalDate.now())) {
            failures.add(new Failure(CheckCode.NOT_EXPIRED, lot.lotNo(), lot.expiryDate().toString()));
        }
        if (!points.allows(p.id(), material.id())) {
            failures.add(new Failure(CheckCode.POINT_MATERIAL, material.code(), p.code()));
        }
        if (r.batch() == null) {
            failures.add(new Failure(CheckCode.ACTIVE_BATCH, r.equipment().stream().map(EquipmentRef::code)
                    .collect(Collectors.joining("、"))));
        } else if (!workOrders.consumes(r.batch().workOrderId(), r.operationId(), material.id())) {
            String opCode = r.operationId() == null ? "-" : Optional.ofNullable(ops().get(r.operationId()))
                    .map(OperationCatalog.OperationRef::code).orElse("-");
            failures.add(new Failure(CheckCode.BOM_MATERIAL, material.code(), r.batch().batchCode(), opCode));
        }
        List<CheckResult> results = checks.grade(failures);
        EquipmentRef recordEquipment = r.batch() != null
                ? new EquipmentRef(r.batch().equipmentId(), r.batch().equipmentCode(), null) : firstEquipment;
        Where where = where(r, recordEquipment, lot.id(), lot.lotNo(), material.id());
        if (results.stream().anyMatch(x -> x.level() == CheckLevel.BLOCK)) {
            checks.recordSeparately(results, where);
            throw new BusinessException("production.feeding.blocked", results.stream()
                    .filter(x -> x.level() == CheckLevel.BLOCK).map(CheckResult::message)
                    .collect(Collectors.joining("；")));
        }
        List<CheckResult> warnings = results;
        if (!warnings.isEmpty()) {
            checks.record(warnings, where);
        }

        // 换料：先把旧批次下下来
        LoadView replaced = null;
        Optional<Row> existing = lockActive(p.id());
        if (existing.isPresent()) {
            if (in.previousRemaining() == null) {
                throw new BusinessException("production.feeding.remainingRequired", p.code(), existing.get().lotNo(),
                        plain(existing.get().currentQty()));
            }
            replaced = unload(existing.get(), in.previousRemaining(), in.remark());
        }

        // 上料：线边库 → 上料点
        long location = warehouses.feedingPointLocation(p.id(), p.code(), p.name());
        String user = CurrentUser.username();
        String equipmentIds = json.writeValueAsString(r.equipment().stream().map(EquipmentRef::id).toList());
        long id = jdbc.sql("""
                        insert into production.material_load (feeding_point_id, point_code, location_id, equipment_ids,
                            equipment_codes, line_id, operation_id, warehouse_id, lot_id, lot_no, material_id,
                            loaded_qty, current_qty, batch_id, batch_code, work_order_id, status, remark, loaded_by,
                            loaded_at)
                        values (:p, :pc, :loc, cast(:eids as jsonb), :ecodes, :line, :op, :w, :lot, :lotNo, :m, :q, :q,
                            :b, :bc, :wo, 'LOADED', :remark, :u, now())
                        returning id""")
                .param("p", p.id()).param("pc", p.code()).param("loc", location).param("eids", equipmentIds)
                .param("ecodes", truncate(r.equipment().stream().map(EquipmentRef::code)
                        .collect(Collectors.joining(",")), 500))
                .param("line", r.lineId()).param("op", r.operationId()).param("w", source.warehouseId())
                .param("lot", lot.id()).param("lotNo", lot.lotNo()).param("m", material.id()).param("q", qty)
                .param("b", r.batch() == null ? null : r.batch().batchId())
                .param("bc", r.batch() == null ? null : r.batch().batchCode())
                .param("wo", r.batch() == null ? null : r.batch().workOrderId())
                .param("remark", text(in.remark())).param("u", user)
                .query(Long.class).single();
        DocRef ref = new DocRef(DOC_TYPE, id, p.code(), null);
        posting.post(List.of(
                new Movement(MovementType.LOAD_TO_POINT, source.warehouseId(), lot.id(), null, qty.negate(), ref,
                        null, null),
                new Movement(MovementType.LOAD_TO_POINT, location, lot.id(), null, qty, ref, null, null)));
        return new LoadResult(view(id), replaced, warnings);
    }

    private Where where(Resolved r, EquipmentRef equipment, Long lotId, String lotNo, Long materialId) {
        return new Where(r.point().id(), r.point().code(), equipment == null ? null : equipment.id(),
                equipment == null ? null : equipment.code(), r.lineId(), r.operationId(), lotId, lotNo, materialId,
                r.batch() == null ? null : r.batch().batchCode(), r.batch() == null ? null : r.batch().workOrderId());
    }

    // ---------- 下料 ----------

    @Transactional
    LoadView unload(UnloadRequest in) {
        Row row = lock(in.loadId());
        if (row.status() != LoadStatus.LOADED) {
            throw new BusinessException("production.feeding.notLoaded", row.pointCode(), row.lotNo());
        }
        BigDecimal remaining = in.remaining() != null ? in.remaining() : row.currentQty();
        return unload(row, remaining, in.remark());
    }

    /** 剩余量退回线边库，"现在的数量 − 剩余量"记为消耗 */
    private LoadView unload(Row row, BigDecimal remaining, String remark) {
        if (remaining.compareTo(row.currentQty()) > 0) {
            throw new BusinessException("production.feeding.remainingOverCurrent", row.lotNo(), plain(remaining),
                    plain(row.currentQty()));
        }
        BigDecimal consumed = row.currentQty().subtract(remaining);
        DocRef ref = new DocRef(DOC_TYPE, row.id(), row.pointCode(), null);
        List<Movement> movements = new ArrayList<>();
        if (remaining.signum() > 0) {
            movements.add(new Movement(MovementType.UNLOAD_FROM_POINT, row.locationId(), row.lotId(), null,
                    remaining.negate(), ref, null, text(remark)));
            movements.add(new Movement(MovementType.UNLOAD_FROM_POINT, row.warehouseId(), row.lotId(), null,
                    remaining, ref, null, text(remark)));
        }
        if (consumed.signum() > 0) {
            movements.add(new Movement(MovementType.CONSUME_UNLOAD, row.locationId(), row.lotId(), null,
                    consumed.negate(), ref, null, text(remark)));
        }
        if (!movements.isEmpty()) {
            posting.post(movements);
        }
        jdbc.sql("""
                        update production.material_load set status = 'UNLOADED', remaining_qty = :r, consumed_qty = :c,
                            current_qty = 0, unloaded_by = :u, unloaded_at = now(), version = version + 1
                        where id = :id""")
                .param("r", remaining).param("c", consumed).param("u", CurrentUser.username()).param("id", row.id())
                .update();
        return view(row.id());
    }

    // ---------- 上料点库存调整 ----------

    @Transactional
    LoadView adjust(long loadId, AdjustRequest in) {
        Row row = lock(loadId);
        if (row.version() != in.version()) {
            throw BusinessException.staleVersion();
        }
        if (row.status() != LoadStatus.LOADED) {
            throw new BusinessException("production.feeding.notLoaded", row.pointCode(), row.lotNo());
        }
        String reason = in.reasonCode().strip();
        if (!dictionaries.isReferenceable(ProductionDeclarations.POINT_ADJUST_REASON, reason)) {
            throw new BusinessException("production.request.reasonInvalid", reason);
        }
        BigDecimal diff = in.quantity().subtract(row.currentQty());
        if (diff.signum() == 0) {
            throw new BusinessException("production.feeding.adjustNoChange");
        }
        DocRef ref = new DocRef(DOC_TYPE, row.id(), row.pointCode(), null);
        List<Movement> movements = new ArrayList<>();
        movements.add(new Movement(MovementType.ADJUST_POINT, row.locationId(), row.lotId(), null, diff, ref, reason,
                text(in.remark())));
        if (in.mode() == AdjustMode.TRANSFER) {
            movements.add(new Movement(MovementType.ADJUST_POINT, row.warehouseId(), row.lotId(), null,
                    diff.negate(), ref, reason, text(in.remark())));
        }
        posting.post(movements);
        String user = CurrentUser.username();
        jdbc.sql("update production.material_load set current_qty = :q, version = version + 1 where id = :id")
                .param("q", in.quantity()).param("id", row.id()).update();
        jdbc.sql("""
                        insert into production.point_adjustment (load_id, mode, qty_before, qty_after, reason_code,
                            remark, created_by, created_at)
                        values (:l, :m, :b, :a, :r, :remark, :u, now())""")
                .param("l", row.id()).param("m", in.mode().name()).param("b", row.currentQty())
                .param("a", in.quantity()).param("r", reason).param("remark", text(in.remark())).param("u", user)
                .update();
        LoadView after = view(row.id());
        audit.record(ENTITY, row.id(), AuditLog.UPDATE, row.pointCode() + " " + row.lotNo(),
                Map.of("action", "adjust", "mode", in.mode(), "before", plain(row.currentQty()),
                        "after", plain(in.quantity()), "reason", reason));
        return after;
    }

    @Transactional(readOnly = true)
    List<AdjustmentView> adjustments(long loadId) {
        return jdbc.sql("""
                        select id, load_id, mode, qty_before, qty_after, reason_code, remark, created_by, created_at
                        from production.point_adjustment where load_id = :l order by created_at desc, id desc""")
                .param("l", loadId)
                .query((rs, i) -> new AdjustmentView(rs.getLong(1), rs.getLong(2), AdjustMode.valueOf(rs.getString(3)),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getString(6),
                        dictionaries.label(ProductionDeclarations.POINT_ADJUST_REASON, rs.getString(6)),
                        rs.getString(7), rs.getString(8), rs.getObject(9, OffsetDateTime.class)))
                .list();
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<LoadView> search(LoadSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        StringBuilder where = new StringBuilder(" where true");
        Map<String, Object> params = new HashMap<>();
        if (s.status() != null) {
            where.append(" and status = :status");
            params.put("status", s.status().name());
        }
        if (s.lineId() != null) {
            where.append(" and line_id = :line");
            params.put("line", s.lineId());
        }
        if (s.from() != null) {
            where.append(" and loaded_at >= :from");
            params.put("from", s.from());
        }
        if (s.to() != null) {
            where.append(" and loaded_at < :to");
            params.put("to", s.to());
        }
        if (StringUtils.hasText(s.keyword())) {
            String k = "%" + s.keyword().strip().toUpperCase() + "%";
            List<Long> materialIds = materials.searchActive(s.keyword().strip(), null, 200).stream()
                    .map(MaterialInfo::id).toList();
            where.append(" and (upper(point_code) like :k or upper(lot_no) like :k"
                    + " or upper(coalesce(equipment_codes, '')) like :k or upper(coalesce(batch_code, '')) like :k");
            if (!materialIds.isEmpty()) {
                where.append(" or material_id in (:mids)");
                params.put("mids", materialIds);
            }
            where.append(")");
            params.put("k", k);
        }
        long total = jdbc.sql("select count(*) from production.material_load" + where).params(params)
                .query(Long.class).single();
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from production.material_load" + where
                        + " order by loaded_at desc, id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(FeedingService::row).list();
        return new PageResult<>(views(rows), total, page, size);
    }

    private LoadView view(long id) {
        return views(List.of(jdbc.sql("select " + COLUMNS + " from production.material_load where id = :id")
                .param("id", id).query(FeedingService::row).single())).getFirst();
    }

    private List<LoadView> views(List<Row> rows) {
        Map<Long, PlantDirectory.LineRef> lines = rows.isEmpty() ? Map.of() : lines();
        Map<Long, OperationCatalog.OperationRef> ops = rows.isEmpty() ? Map.of() : ops();
        Map<Long, Optional<MaterialInfo>> materialCache = new HashMap<>();
        Map<Long, Optional<WarehouseView>> warehouseCache = new HashMap<>();
        return rows.stream().map(r -> {
            Optional<MaterialInfo> m = materialCache.computeIfAbsent(r.materialId(), materials::findById);
            Optional<WarehouseView> w = warehouseCache.computeIfAbsent(r.warehouseId(), warehouses::find);
            PlantDirectory.LineRef line = r.lineId() == null ? null : lines.get(r.lineId());
            OperationCatalog.OperationRef op = r.operationId() == null ? null : ops.get(r.operationId());
            return new LoadView(r.id(), r.pointId(), r.pointCode(), r.equipmentCodes(), r.lineId(),
                    line == null ? null : (line.name() == null ? line.code() : line.name()), r.operationId(),
                    op == null ? null : op.code(), r.warehouseId(), w.map(WarehouseView::code).orElse(null),
                    r.lotId(), r.lotNo(), r.materialId(), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null), m.map(MaterialInfo::unit).orElse(null), r.loadedQty(),
                    r.currentQty(), r.remainingQty(), r.consumedQty(), r.batchCode(), r.workOrderId(), r.status(),
                    r.remark(), r.version(), r.loadedBy(), r.loadedAt(), r.unloadedBy(), r.unloadedAt());
        }).toList();
    }

    private Map<Long, PlantDirectory.LineRef> lines() {
        return plants.lines().stream().collect(Collectors.toMap(PlantDirectory.LineRef::id, l -> l));
    }

    private Map<Long, OperationCatalog.OperationRef> ops() {
        return operations.refs().stream().collect(Collectors.toMap(OperationCatalog.OperationRef::id, o -> o));
    }

    // ---------- 行 ----------

    private record Row(long id, long pointId, String pointCode, long locationId, String equipmentCodes, Long lineId,
                       Long operationId, long warehouseId, long lotId, String lotNo, long materialId,
                       BigDecimal loadedQty, BigDecimal currentQty, BigDecimal remainingQty, BigDecimal consumedQty,
                       String batchCode, Long workOrderId, LoadStatus status, String remark, int version,
                       String loadedBy, OffsetDateTime loadedAt, String unloadedBy, OffsetDateTime unloadedAt) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                (Long) rs.getObject(6), (Long) rs.getObject(7), rs.getLong(8), rs.getLong(9), rs.getString(10),
                rs.getLong(11), rs.getBigDecimal(12), rs.getBigDecimal(13), rs.getBigDecimal(14),
                rs.getBigDecimal(15), rs.getString(16), (Long) rs.getObject(17), LoadStatus.valueOf(rs.getString(18)),
                rs.getString(19), rs.getInt(20), rs.getString(21), rs.getObject(22, OffsetDateTime.class),
                rs.getString(23), rs.getObject(24, OffsetDateTime.class));
    }

    private Optional<Row> activeLoad(long pointId) {
        return jdbc.sql("select " + COLUMNS + " from production.material_load where feeding_point_id = :p"
                        + " and status = 'LOADED'")
                .param("p", pointId).query(FeedingService::row).optional();
    }

    private Optional<Row> lockActive(long pointId) {
        return jdbc.sql("select " + COLUMNS + " from production.material_load where feeding_point_id = :p"
                        + " and status = 'LOADED' for update")
                .param("p", pointId).query(FeedingService::row).optional();
    }

    private Row lock(long id) {
        return jdbc.sql("select " + COLUMNS + " from production.material_load where id = :id for update")
                .param("id", id).query(FeedingService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("production.feeding.loadNotFound", String.valueOf(id)));
    }

    private static String plain(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString();
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
