package com.wisdytech.mes.quality.disposition;

import com.wisdytech.mes.execution.UnitDispositions;
import com.wisdytech.mes.execution.UnitDispositions.NgSearch;
import com.wisdytech.mes.execution.UnitDispositions.StepOption;
import com.wisdytech.mes.execution.UnitDispositions.UnitInfo;
import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.LotQualityControl;
import com.wisdytech.mes.inventory.MovementType;
import com.wisdytech.mes.inventory.StockPosting;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.inventory.StockPosting.Movement;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.LotInfo;
import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.BatchDirectory.BatchSummary;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.quality.config.QualityDeclarations;
import com.wisdytech.mes.quality.disposition.DispositionDtos.Action;
import com.wisdytech.mes.quality.disposition.DispositionDtos.CreateDisposition;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionDetail;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionItemView;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionSearch;
import com.wisdytech.mes.quality.disposition.DispositionDtos.DispositionView;
import com.wisdytech.mes.quality.disposition.DispositionDtos.ReworkTarget;
import com.wisdytech.mes.quality.disposition.DispositionDtos.TargetType;
import com.wisdytech.mes.quality.disposition.DispositionDtos.UnitRow;
import com.wisdytech.mes.quality.disposition.DispositionDtos.UnitSearch;
import com.wisdytech.mes.quality.hold.HoldDtos;
import com.wisdytech.mes.quality.hold.HoldService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 不良品处置（2026-11-26）：提交即生效。在制品通过 execution 的 {@link UnitDispositions} 改状态（同一个事务）；
 * 物料批次让步接收 = 改回放行，报废 = 把各仓库的结存过账报掉（批次保持冻结）。
 * 处置过的对象在所有冻结单里都改成"已处置"。
 * <p>
 * 第 1 批只用权限控制（quality.disposition.dispose）；以后接审批流时，审批模板配 0 个节点就和现在一样（待更新 U-067）。
 */
@Service
class DispositionService {

    static final String ENTITY = "quality.disposition";
    static final String DOC_TYPE = "QUALITY_DISPOSITION";

    private final JdbcClient jdbc;
    private final UnitDispositions units;
    private final BatchDirectory batches;
    private final StockQueries stock;
    private final StockPosting posting;
    private final LotQualityControl lotQuality;
    private final MaterialCatalog materials;
    private final HoldService holds;
    private final CodeGenerator codes;
    private final Dictionaries dictionaries;
    private final AuditLog audit;

    DispositionService(JdbcClient jdbc, UnitDispositions units, BatchDirectory batches, StockQueries stock,
                       StockPosting posting, LotQualityControl lotQuality, MaterialCatalog materials,
                       HoldService holds, CodeGenerator codes, Dictionaries dictionaries, AuditLog audit) {
        this.jdbc = jdbc;
        this.units = units;
        this.batches = batches;
        this.stock = stock;
        this.posting = posting;
        this.lotQuality = lotQuality;
        this.materials = materials;
        this.holds = holds;
        this.codes = codes;
        this.dictionaries = dictionaries;
        this.audit = audit;
    }

    record Row(long id, String code, TargetType targetType, Action action, String reasonCode, String remark,
               Long holdId, String createdBy, OffsetDateTime createdAt, int itemCount) {
    }

    // ---------- 待处置 ----------

    /** 出站 NG、等处置的在制品 */
    @Transactional(readOnly = true)
    PageResult<UnitRow> pendingUnits(UnitSearch s) {
        PageResult<UnitInfo> page = units.ngUnits(new NgSearch(s.operationId(), s.batchId(), s.keyword(), s.page(),
                s.size()));
        return new PageResult<>(unitRows(page.items()), page.total(), page.page(), page.size());
    }

    /** 扫码或从冻结单带过来的在制品，带现在能用的处置方式 */
    @Transactional(readOnly = true)
    List<UnitRow> unitsByCodes(List<String> codes) {
        return unitRows(units.findAll(codes == null ? List.of() : codes));
    }

    @Transactional(readOnly = true)
    List<ReworkTarget> reworkTargets(String code) {
        return units.reworkTargets(code).stream()
                .map(o -> new ReworkTarget(o.operationId(), o.operationCode(), o.seq(), o.maxRefeeds(), o.refeeds(),
                        o.current()))
                .toList();
    }

    // ---------- 处置 ----------

    @Transactional
    DispositionDetail create(CreateDisposition in) {
        String reason = StringUtils.hasText(in.reasonCode()) ? in.reasonCode().strip() : null;
        if (reason == null && (in.action() == Action.CONCESSION || in.action() == Action.SCRAP)) {
            throw new BusinessException("quality.disposition.reasonRequired");
        }
        if (reason != null && !dictionaries.isReferenceable(QualityDeclarations.DISPOSITION_REASON, reason)) {
            throw new BusinessException("quality.disposition.reasonInvalid", reason);
        }
        if (in.holdId() != null && holds.codeOf(in.holdId()).isEmpty()) {
            throw BusinessException.notFound("quality.hold.notFound", String.valueOf(in.holdId()));
        }
        if (in.targetType() == TargetType.MATERIAL_LOT
                && (in.action() == Action.REWORK || in.action() == Action.RETEST)) {
            throw new BusinessException("quality.disposition.actionNotForLot");
        }
        String code = codes.next(QualityDeclarations.DISPOSITION_NO);
        String remark = StringUtils.hasText(in.remark()) ? in.remark().strip() : null;
        long id = jdbc.sql("""
                        insert into quality.disposition (code, target_type, action, reason_code, remark, hold_id,
                            created_by, created_at)
                        values (:code, :type, :action, :reason, :remark, :hold, :u, now())
                        returning id""")
                .param("code", code).param("type", in.targetType().name()).param("action", in.action().name())
                .param("reason", reason).param("remark", remark).param("hold", in.holdId())
                .param("u", CurrentUser.username()).query(Long.class).single();
        List<String> holdCodes = in.targetType() == TargetType.UNIT
                ? disposeUnits(id, in)
                : disposeLots(id, code, in, remark);
        DispositionDetail created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("disposition", created.disposition(),
                "targets", created.items().stream().map(DispositionItemView::targetCode).toList(),
                "holds", holdCodes));
        return created;
    }

    private List<String> disposeUnits(long id, CreateDisposition in) {
        List<String> wanted = in.unitCodes() == null ? List.of()
                : in.unitCodes().stream().filter(StringUtils::hasText).map(String::strip).distinct().toList();
        if (wanted.isEmpty()) {
            throw new BusinessException("quality.disposition.noTarget");
        }
        if (in.action() == Action.REWORK && in.targetOperationId() == null) {
            throw new BusinessException("quality.disposition.targetOperationRequired");
        }
        List<Long> ids = new ArrayList<>();
        for (String c : wanted) {
            UnitInfo before = units.find(c)
                    .orElseThrow(() -> BusinessException.notFound("quality.disposition.unitNotFound", c));
            Long stepId = null;
            String targetOp = null;
            if (in.action() == Action.REWORK) {
                StepOption step = units.reworkTargets(c).stream()
                        .filter(o -> o.operationId() == in.targetOperationId()).findFirst()
                        .orElseThrow(() -> new BusinessException("quality.disposition.operationNotInRoute", c));
                stepId = step.stepId();
                targetOp = step.operationCode();
            } else if (in.action() == Action.RETEST) {
                targetOp = before.operationCode();
            }
            UnitInfo after = units.apply(c, UnitDispositions.Action.valueOf(in.action().name()), stepId);
            jdbc.sql("""
                            insert into quality.disposition_item (disposition_id, target_id, target_code, material_id,
                                batch_id, work_order_id, operation_id, operation_code, state_before, state_after,
                                ng_code, target_step_id, target_operation_code)
                            values (:d, :id, :code, :m, :b, :wo, :op, :opCode, :before, :after, :ng, :step, :targetOp)""")
                    .param("d", id).param("id", before.id()).param("code", before.code())
                    .param("m", before.materialId()).param("b", before.batchId()).param("wo", before.workOrderId())
                    .param("op", before.operationId()).param("opCode", before.operationCode())
                    .param("before", before.state()).param("after", after.state())
                    .param("ng", "NG".equals(before.lastResult()) ? before.lastNgCode() : null)
                    .param("step", stepId).param("targetOp", targetOp).update();
            ids.add(before.id());
        }
        return holds.markDisposed(HoldDtos.TargetType.UNIT, ids, id);
    }

    private List<String> disposeLots(long id, String code, CreateDisposition in, String remark) {
        List<Long> wanted = in.lotIds() == null ? List.of() : in.lotIds().stream().distinct().toList();
        if (wanted.isEmpty()) {
            throw new BusinessException("quality.disposition.noTarget");
        }
        Map<Long, LotInfo> found = stock.lots(wanted).stream()
                .collect(Collectors.toMap(LotInfo::id, Function.identity()));
        DocRef ref = new DocRef(DOC_TYPE, id, code, null);
        for (Long lotId : wanted) {
            LotInfo lot = Optional.ofNullable(found.get(lotId)).orElseThrow(
                    () -> BusinessException.notFound("quality.hold.lotNotFound", String.valueOf(lotId)));
            if (lot.quality() == LotQuality.RELEASED) {
                throw new BusinessException("quality.disposition.lotReleased", lot.lotNo());
            }
            BigDecimal scrapped = null;
            LotQuality after;
            if (in.action() == Action.CONCESSION) {
                lotQuality.change(lot.id(), LotQuality.RELEASED, ref, remark);
                after = LotQuality.RELEASED;
            } else {
                List<StockRow> rows = stock.stockOfLot(lot.id());
                List<Movement> movements = rows.stream()
                        .map(r -> new Movement(MovementType.QUALITY_SCRAP, r.warehouseId(), lot.id(), null,
                                r.qty().negate(), ref, in.reasonCode(), remark))
                        .toList();
                if (!movements.isEmpty()) {
                    posting.post(movements);
                }
                scrapped = rows.stream().map(StockRow::qty).reduce(BigDecimal.ZERO, BigDecimal::add);
                lotQuality.change(lot.id(), LotQuality.BLOCKED, ref, remark);
                after = LotQuality.BLOCKED;
            }
            jdbc.sql("""
                            insert into quality.disposition_item (disposition_id, target_id, target_code, material_id,
                                state_before, state_after, scrap_qty)
                            values (:d, :id, :code, :m, :before, :after, :qty)""")
                    .param("d", id).param("id", lot.id()).param("code", lot.lotNo()).param("m", lot.materialId())
                    .param("before", lot.quality().name()).param("after", after.name()).param("qty", scrapped)
                    .update();
        }
        return holds.markDisposed(HoldDtos.TargetType.MATERIAL_LOT, wanted, id);
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    PageResult<DispositionView> search(DispositionSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        String where = " " + """
                 where (cast(:type as text) is null or d.target_type = :type)
                   and (cast(:action as text) is null or d.action = :action)
                   and (cast(:k as text) is null or upper(d.code) like :k
                        or exists (select 1 from quality.disposition_item x
                                   where x.disposition_id = d.id and upper(x.target_code) like :k))""";
        Map<String, Object> params = new HashMap<>();
        params.put("type", s.targetType() == null ? null : s.targetType().name());
        params.put("action", s.action() == null ? null : s.action().name());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        long total = jdbc.sql("select count(*) from quality.disposition d" + where).params(params)
                .query(Long.class).single();
        List<Row> rows = jdbc.sql(SELECT + where + " order by d.created_at desc, d.id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(DispositionService::row).list();
        Map<Long, String> holdCodes = holds.codesOf(rows.stream().map(Row::holdId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet()));
        return new PageResult<>(rows.stream().map(r -> view(r, holdCodes)).toList(), total, page, size);
    }

    @Transactional(readOnly = true)
    DispositionDetail get(long id) {
        Row r = jdbc.sql(SELECT + " where d.id = :id").param("id", id).query(DispositionService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("quality.disposition.notFound", String.valueOf(id)));
        record Item(long id, long targetId, String targetCode, Long materialId, Long batchId, String operationCode,
                    String stateBefore, String stateAfter, String ngCode, String targetOperationCode,
                    BigDecimal scrapQty) {
        }
        List<Item> items = jdbc.sql("""
                        select id, target_id, target_code, material_id, batch_id, operation_code, state_before,
                            state_after, ng_code, target_operation_code, scrap_qty
                        from quality.disposition_item where disposition_id = :id order by target_code""")
                .param("id", id)
                .query((rs, i) -> new Item(rs.getLong(1), rs.getLong(2), rs.getString(3), (Long) rs.getObject(4),
                        (Long) rs.getObject(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getBigDecimal(11)))
                .list();
        Map<Long, BatchSummary> batchInfo = batches.findAll(items.stream().map(Item::batchId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(BatchSummary::id, Function.identity()));
        Map<Long, Optional<MaterialInfo>> materialCache = new HashMap<>();
        List<DispositionItemView> views = items.stream().map(i -> {
            Optional<MaterialInfo> m = i.materialId() == null ? Optional.empty()
                    : materialCache.computeIfAbsent(i.materialId(), materials::findById);
            return new DispositionItemView(i.id(), i.targetId(), i.targetCode(), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null),
                    i.batchId() == null ? null : Optional.ofNullable(batchInfo.get(i.batchId()))
                            .map(BatchSummary::code).orElse(null),
                    i.operationCode(), i.stateBefore(), i.stateAfter(), i.ngCode(), i.targetOperationCode(),
                    i.scrapQty());
        }).toList();
        Map<Long, String> holdCodes = r.holdId() == null ? Map.of() : holds.codesOf(List.of(r.holdId()));
        return new DispositionDetail(view(r, holdCodes), views);
    }

    // ---------- 内部 ----------

    private List<UnitRow> unitRows(List<UnitInfo> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, BatchSummary> batchInfo = batches.findAll(list.stream().map(UnitInfo::batchId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(BatchSummary::id, Function.identity()));
        Set<Long> held = heldUnits(list.stream().map(UnitInfo::id).toList());
        Map<Long, Optional<MaterialInfo>> materialCache = new HashMap<>();
        List<UnitRow> rows = new ArrayList<>();
        for (UnitInfo u : list) {
            Optional<MaterialInfo> m = materialCache.computeIfAbsent(u.materialId(), materials::findById);
            rows.add(new UnitRow(u.id(), u.code(), u.state(), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null),
                    Optional.ofNullable(batchInfo.get(u.batchId())).map(BatchSummary::code).orElse(null),
                    u.operationCode(), u.lastResult(), "NG".equals(u.lastResult()) ? u.lastNgCode() : null,
                    u.lastTime(), held.contains(u.id()), actions(u.state())));
        }
        return rows;
    }

    /** 等处置：四种都能用；等下一道（例如被冻结的好品）：返工、复测、报废；其他状态不能处置 */
    static List<Action> actions(String state) {
        return switch (state) {
            case "HOLD_NG" -> List.of(Action.REWORK, Action.RETEST, Action.CONCESSION, Action.SCRAP);
            case "WAITING" -> List.of(Action.REWORK, Action.RETEST, Action.SCRAP);
            default -> List.of();
        };
    }

    private Set<Long> heldUnits(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        select distinct target_id from quality.hold_item
                        where status = 'HELD' and target_type = 'UNIT' and target_id in (:ids)""")
                .param("ids", List.copyOf(ids)).query(Long.class).list());
    }

    private DispositionView view(Row r, Map<Long, String> holdCodes) {
        return new DispositionView(r.id(), r.code(), r.targetType(), r.action(), r.reasonCode(),
                r.reasonCode() == null ? null : dictionaries.label(QualityDeclarations.DISPOSITION_REASON,
                        r.reasonCode()),
                r.remark(), r.holdId(), r.holdId() == null ? null : holdCodes.get(r.holdId()), r.itemCount(),
                r.createdBy(), r.createdAt());
    }

    private static final String SELECT = """
            select d.id, d.code, d.target_type, d.action, d.reason_code, d.remark, d.hold_id, d.created_by,
                d.created_at, (select count(*) from quality.disposition_item i where i.disposition_id = d.id)
            from quality.disposition d""";

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getLong(1), rs.getString(2), TargetType.valueOf(rs.getString(3)),
                Action.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6), (Long) rs.getObject(7),
                rs.getString(8), rs.getObject(9, OffsetDateTime.class), rs.getInt(10));
    }
}
