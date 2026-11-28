package com.wisdytech.mes.quality.hold;

import com.wisdytech.mes.execution.UnitDispositions;
import com.wisdytech.mes.execution.UnitDispositions.UnitInfo;
import com.wisdytech.mes.inventory.LotQuality;
import com.wisdytech.mes.inventory.LotQualityControl;
import com.wisdytech.mes.inventory.StockPosting.DocRef;
import com.wisdytech.mes.inventory.StockQueries;
import com.wisdytech.mes.inventory.StockQueries.LotInfo;
import com.wisdytech.mes.inventory.StockQueries.StockRow;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationRef;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.BatchDirectory.BatchSummary;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CodeGenerator;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.quality.config.QualityDeclarations;
import com.wisdytech.mes.quality.hold.HoldDtos.BatchOption;
import com.wisdytech.mes.quality.hold.HoldDtos.CreateHold;
import com.wisdytech.mes.quality.hold.HoldDtos.EquipmentOption;
import com.wisdytech.mes.quality.hold.HoldDtos.EquipmentWindow;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldDetail;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldItemView;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldSearch;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldStatus;
import com.wisdytech.mes.quality.hold.HoldDtos.HoldView;
import com.wisdytech.mes.quality.hold.HoldDtos.ItemStatus;
import com.wisdytech.mes.quality.hold.HoldDtos.LotOption;
import com.wisdytech.mes.quality.hold.HoldDtos.OperationOption;
import com.wisdytech.mes.quality.hold.HoldDtos.ReleaseRequest;
import com.wisdytech.mes.quality.hold.HoldDtos.TargetType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 冻结单（2026-11-26）：新建即生效；逐个或整单放行（必须写原因，不改任何数量）；全部放行或处置完自动关闭。
 * <ul>
 *   <li>在制品、生产批次：写冻结对象，进站时由 {@link HoldSnapshot} 拦截；</li>
 *   <li>物料批次：通过库存核心改成冻结（记住原来的状态），放行时如果没有别的冻结单还冻着它，就恢复原来的状态。</li>
 * </ul>
 */
@Service
public class HoldService {

    static final String ENTITY = "quality.hold";
    static final String DOC_TYPE = "QUALITY_HOLD";
    /** "设备 + 时间段"一次最多圈定的在制品数，超过要缩小时间段 */
    static final int WINDOW_LIMIT = 5000;
    static final Duration WINDOW_MAX = Duration.ofDays(31);

    private final JdbcClient jdbc;
    private final UnitDispositions units;
    private final BatchDirectory batches;
    private final StockQueries stock;
    private final LotQualityControl lotQuality;
    private final MaterialCatalog materials;
    private final OperationCatalog operations;
    private final EquipmentDirectory equipment;
    private final CodeGenerator codes;
    private final Dictionaries dictionaries;
    private final AuditLog audit;
    private final HoldSnapshot snapshot;

    HoldService(JdbcClient jdbc, UnitDispositions units, BatchDirectory batches, StockQueries stock,
                LotQualityControl lotQuality, MaterialCatalog materials, OperationCatalog operations,
                EquipmentDirectory equipment, CodeGenerator codes, Dictionaries dictionaries, AuditLog audit,
                HoldSnapshot snapshot) {
        this.jdbc = jdbc;
        this.units = units;
        this.batches = batches;
        this.stock = stock;
        this.lotQuality = lotQuality;
        this.materials = materials;
        this.operations = operations;
        this.equipment = equipment;
        this.codes = codes;
        this.dictionaries = dictionaries;
        this.audit = audit;
        this.snapshot = snapshot;
    }

    record Row(long id, String code, HoldStatus status, String source, String reasonCode, String description,
               Long blockOperationId, String blockOperationCode, String scopeNote, String createdBy,
               OffsetDateTime createdAt, OffsetDateTime closedAt, int version, int itemCount, int heldCount) {
    }

    record ItemRow(long id, long holdId, TargetType type, long targetId, String targetCode, Long materialId,
                   ItemStatus status, String lotQualityBefore, String releasedBy, OffsetDateTime releasedAt,
                   String releaseRemark, Long dispositionId) {
    }

    private record Target(TargetType type, long id, String code, Long materialId, String lotQualityBefore) {
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    public PageResult<HoldView> search(HoldSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        String where = " " + """
                 where (cast(:status as text) is null or h.status = :status)
                   and (cast(:k as text) is null or upper(h.code) like :k
                        or exists (select 1 from quality.hold_item x where x.hold_id = h.id and upper(x.target_code) like :k))""";
        Map<String, Object> params = new HashMap<>();
        params.put("status", s.status() == null ? null : s.status().name());
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        long total = jdbc.sql("select count(*) from quality.hold h" + where).params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql(SELECT + where + " order by h.created_at desc, h.id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(HoldService::row).list();
        return new PageResult<>(rows.stream().map(this::view).toList(), total, page, size);
    }

    @Transactional(readOnly = true)
    public HoldDetail get(long id) {
        Row r = load(id);
        List<ItemRow> items = items("i.hold_id = :id", Map.of("id", id));
        return new HoldDetail(view(r), itemViews(items));
    }

    /** 物料批次的冻结对象里还在冻结中的（不良品处置的"待处置物料批次"） */
    @Transactional(readOnly = true)
    public List<HoldItemView> heldLots() {
        return itemViews(items("i.status = 'HELD' and i.target_type = 'MATERIAL_LOT'", Map.of()));
    }

    // ---------- 新建 ----------

    @Transactional
    public HoldDetail create(CreateHold in) {
        String reason = in.reasonCode().strip();
        if (!dictionaries.isReferenceable(QualityDeclarations.HOLD_REASON, reason)) {
            throw new BusinessException("quality.hold.reasonInvalid", reason);
        }
        OperationRef blockOp = null;
        if (in.blockOperationId() != null) {
            blockOp = operations.refs().stream().filter(o -> o.id() == in.blockOperationId()).findFirst()
                    .orElseThrow(() -> BusinessException.notFound("quality.hold.operationNotFound",
                            String.valueOf(in.blockOperationId())));
            if (blockOp.status() != DataStatus.ACTIVE) {
                throw new BusinessException("quality.hold.operationNotActive", blockOp.code());
            }
        }
        Map<String, Target> targets = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        collectUnits(in.unitCodes(), targets);
        if (in.window() != null) {
            notes.add(collectWindow(in.window(), targets));
        }
        collectBatches(in.batchIds(), targets);
        List<Long> lotIds = in.lotIds() == null ? List.of() : in.lotIds().stream().distinct().toList();
        if (targets.isEmpty() && lotIds.isEmpty()) {
            throw new BusinessException("quality.hold.noTarget");
        }

        String code = codes.next(QualityDeclarations.HOLD_NO);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into quality.hold (code, status, source, reason_code, description, block_operation_id,
                            block_operation_code, scope_note, created_by, created_at, updated_by, updated_at)
                        values (:code, 'OPEN', 'MANUAL', :reason, :desc, :op, :opCode, :note, :u, now(), :u, now())
                        returning id""")
                .param("code", code).param("reason", reason).param("desc", text(in.description()))
                .param("op", blockOp == null ? null : blockOp.id())
                .param("opCode", blockOp == null ? null : blockOp.code())
                .param("note", notes.isEmpty() ? null : truncate(String.join("；", notes), 500))
                .param("u", user).query(Long.class).single();
        // 物料批次：改成冻结，记住原来的状态
        DocRef ref = new DocRef(DOC_TYPE, id, code, null);
        for (LotInfo lot : lots(lotIds)) {
            // 已经被别的冻结单冻着时，"原来的状态"沿用那张冻结单记下的，放行到最后一张时才能恢复对
            String prior = jdbc.sql("""
                            select lot_quality_before from quality.hold_item
                            where status = 'HELD' and target_type = 'MATERIAL_LOT' and target_id = :id
                            order by id limit 1""")
                    .param("id", lot.id()).query(String.class).optional().orElse(null);
            LotQuality before = lotQuality.change(lot.id(), LotQuality.BLOCKED, ref, text(in.description()));
            targets.putIfAbsent("L" + lot.id(), new Target(TargetType.MATERIAL_LOT, lot.id(), lot.lotNo(),
                    lot.materialId(), prior != null ? prior : before.name()));
        }
        for (Target t : targets.values()) {
            jdbc.sql("""
                            insert into quality.hold_item (hold_id, target_type, target_id, target_code, material_id,
                                lot_quality_before)
                            values (:h, :type, :id, :code, :m, :before)""")
                    .param("h", id).param("type", t.type().name()).param("id", t.id()).param("code", t.code())
                    .param("m", t.materialId()).param("before", t.lotQualityBefore()).update();
        }
        evictAfterCommit();
        HoldDetail created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("hold", created.hold(),
                "targets", targets.values().stream().map(t -> t.type() + ":" + t.code()).toList()));
        return created;
    }

    private void collectUnits(List<String> codes, Map<String, Target> targets) {
        if (codes == null || codes.isEmpty()) {
            return;
        }
        List<String> wanted = codes.stream().filter(StringUtils::hasText).map(String::strip).distinct().toList();
        Map<String, UnitInfo> found = units.findAll(wanted).stream()
                .collect(Collectors.toMap(UnitInfo::code, Function.identity(), (a, b) -> a));
        List<String> missing = wanted.stream().filter(c -> !found.containsKey(c)).toList();
        if (!missing.isEmpty()) {
            throw new BusinessException("quality.hold.unitsNotFound", missing.size(),
                    String.join("、", missing.subList(0, Math.min(5, missing.size()))));
        }
        for (String c : wanted) {
            UnitInfo u = found.get(c);
            if (!"SCRAPPED".equals(u.state())) {
                targets.putIfAbsent("U" + u.id(), new Target(TargetType.UNIT, u.id(), u.code(), u.materialId(), null));
            }
        }
    }

    private String collectWindow(EquipmentWindow w, Map<String, Target> targets) {
        if (!w.to().isAfter(w.from())) {
            throw new BusinessException("quality.hold.windowInvalid");
        }
        if (Duration.between(w.from(), w.to()).compareTo(WINDOW_MAX) > 0) {
            throw new BusinessException("quality.hold.windowTooLong", WINDOW_MAX.toDays());
        }
        EquipmentPlacement eq = equipment.findByIds(List.of(w.equipmentId())).stream().findFirst()
                .orElseThrow(() -> BusinessException.notFound("quality.hold.equipmentNotFound",
                        String.valueOf(w.equipmentId())));
        List<UnitInfo> passed = units.passedAt(eq.id(), w.from(), w.to(), WINDOW_LIMIT + 1);
        if (passed.size() > WINDOW_LIMIT) {
            throw new BusinessException("quality.hold.windowTooMany", WINDOW_LIMIT);
        }
        if (passed.isEmpty()) {
            throw new BusinessException("quality.hold.windowEmpty", eq.code());
        }
        for (UnitInfo u : passed) {
            if (!"SCRAPPED".equals(u.state())) {
                targets.putIfAbsent("U" + u.id(), new Target(TargetType.UNIT, u.id(), u.code(), u.materialId(), null));
            }
        }
        return eq.code() + " " + w.from() + " ~ " + w.to() + "（" + passed.size() + "）";
    }

    private void collectBatches(List<Long> ids, Map<String, Target> targets) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<Long> wanted = ids.stream().distinct().toList();
        Map<Long, BatchSummary> found = batches.findAll(wanted).stream()
                .collect(Collectors.toMap(BatchSummary::id, Function.identity()));
        for (Long id : wanted) {
            BatchSummary b = Optional.ofNullable(found.get(id)).orElseThrow(
                    () -> BusinessException.notFound("quality.hold.batchNotFound", String.valueOf(id)));
            targets.putIfAbsent("B" + b.id(), new Target(TargetType.BATCH, b.id(), b.code(), b.productId(), null));
        }
    }

    private List<LotInfo> lots(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, LotInfo> found = stock.lots(ids).stream()
                .collect(Collectors.toMap(LotInfo::id, Function.identity()));
        List<LotInfo> list = new ArrayList<>();
        for (Long id : ids) {
            list.add(Optional.ofNullable(found.get(id)).orElseThrow(
                    () -> BusinessException.notFound("quality.hold.lotNotFound", String.valueOf(id))));
        }
        return list;
    }

    // ---------- 放行 ----------

    @Transactional
    public HoldDetail release(long id, ReleaseRequest in) {
        Row r = load(id);
        String remark = in.remark().strip();
        Set<Long> wanted = new LinkedHashSet<>(in.itemIds());
        List<ItemRow> items = items("i.hold_id = :id and i.id in (:ids)", Map.of("id", id, "ids", List.copyOf(wanted)));
        if (items.size() != wanted.size()) {
            throw BusinessException.notFound("quality.hold.itemNotFound", r.code());
        }
        for (ItemRow it : items) {
            if (it.status() != ItemStatus.HELD) {
                throw new BusinessException("quality.hold.itemNotHeld", it.targetCode());
            }
        }
        String user = CurrentUser.username();
        jdbc.sql("""
                        update quality.hold_item set status = 'RELEASED', released_by = :u, released_at = now(),
                            release_remark = :remark
                        where id in (:ids)""")
                .param("u", user).param("remark", remark).param("ids", List.copyOf(wanted)).update();
        DocRef ref = new DocRef(DOC_TYPE, id, r.code(), null);
        for (ItemRow it : items) {
            if (it.type() == TargetType.MATERIAL_LOT && !stillHeld(TargetType.MATERIAL_LOT, it.targetId())) {
                LotQuality restore = it.lotQualityBefore() == null ? LotQuality.RELEASED
                        : LotQuality.valueOf(it.lotQualityBefore());
                lotQuality.change(it.targetId(), restore, ref, remark);
            }
        }
        closeIfDone(List.of(id));
        evictAfterCommit();
        HoldDetail after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, r.code(), Map.of("action", "release", "remark", remark,
                "items", items.stream().map(ItemRow::targetCode).toList()));
        return after;
    }

    // ---------- 给不良品处置用 ----------

    /**
     * 对象被处置了：所有冻结单里冻着它的对象改成"已处置"，冻结单都处理完了就关闭。返回涉及的冻结单号。
     */
    @Transactional
    public List<String> markDisposed(TargetType type, Collection<Long> targetIds, long dispositionId) {
        if (targetIds.isEmpty()) {
            return List.of();
        }
        List<Long> holdIds = jdbc.sql("""
                        update quality.hold_item set status = 'DISPOSED', disposition_id = :d, released_by = :u,
                            released_at = now()
                        where status = 'HELD' and target_type = :type and target_id in (:ids)
                        returning hold_id""")
                .param("d", dispositionId).param("u", CurrentUser.username()).param("type", type.name())
                .param("ids", List.copyOf(targetIds)).query(Long.class).list();
        List<Long> distinct = holdIds.stream().distinct().toList();
        closeIfDone(distinct);
        evictAfterCommit();
        if (distinct.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select code from quality.hold where id in (:ids) order by code").param("ids", distinct)
                .query(String.class).list();
    }

    /** 冻结单是否存在（处置单从冻结单转过来时校验） */
    @Transactional(readOnly = true)
    public Optional<String> codeOf(long holdId) {
        return jdbc.sql("select code from quality.hold where id = :id").param("id", holdId).query(String.class)
                .optional();
    }

    @Transactional(readOnly = true)
    public Map<Long, String> codesOf(Collection<Long> holdIds) {
        if (holdIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> map = new HashMap<>();
        jdbc.sql("select id, code from quality.hold where id in (:ids)").param("ids", List.copyOf(holdIds))
                .query((rs, i) -> map.put(rs.getLong(1), rs.getString(2))).list();
        return map;
    }

    // ---------- 选项 ----------

    @Transactional(readOnly = true)
    public List<OperationOption> operationOptions() {
        return operations.refs().stream().filter(o -> o.status() == DataStatus.ACTIVE)
                .map(o -> new OperationOption(o.id(), o.code(), o.names())).toList();
    }

    @Transactional(readOnly = true)
    public List<BatchOption> batchOptions(String keyword) {
        return batches.searchOpen(StringUtils.hasText(keyword) ? keyword.strip() : null, null, 50).stream()
                .map(b -> new BatchOption(b.id(), b.code(), b.status().name(), b.productCode(), b.productName()))
                .toList();
    }

    /** 按批次号找物料批次（可能几个物料用同一个批次号），带各仓库的结存合计 */
    @Transactional(readOnly = true)
    public List<LotOption> lotOptions(String lotNo) {
        if (!StringUtils.hasText(lotNo)) {
            return List.of();
        }
        List<LotOption> list = new ArrayList<>();
        for (LotInfo l : stock.lotsByNo(lotNo.strip())) {
            Optional<MaterialInfo> m = materials.findById(l.materialId());
            BigDecimal qty = stock.stockOfLot(l.id()).stream().map(StockRow::qty).reduce(BigDecimal.ZERO,
                    BigDecimal::add);
            list.add(new LotOption(l.id(), l.lotNo(), l.materialId(), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null), l.quality().name(), qty,
                    m.map(MaterialInfo::unit).orElse(null)));
        }
        return list;
    }

    @Transactional(readOnly = true)
    public List<EquipmentOption> equipmentOptions(String keyword) {
        return equipment.searchActive(null, null, StringUtils.hasText(keyword) ? keyword.strip() : null).stream()
                .limit(50).map(e -> new EquipmentOption(e.id(), e.code(), e.name())).toList();
    }

    // ---------- 内部 ----------

    private boolean stillHeld(TargetType type, long targetId) {
        return jdbc.sql("""
                        select count(*) from quality.hold_item where status = 'HELD' and target_type = :t and target_id = :id""")
                .param("t", type.name()).param("id", targetId).query(Long.class).single() > 0;
    }

    private void closeIfDone(List<Long> holdIds) {
        if (holdIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        update quality.hold h set status = 'CLOSED', closed_at = now(), version = version + 1,
                            updated_by = :u, updated_at = now()
                        where h.id in (:ids) and h.status = 'OPEN'
                          and not exists (select 1 from quality.hold_item i where i.hold_id = h.id and i.status = 'HELD')""")
                .param("u", CurrentUser.username()).param("ids", holdIds).update();
    }

    /** 提交以后再清快照：提交前清掉，别的线程可能又把旧数据读回快照 */
    private void evictAfterCommit() {
        snapshot.evict();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    snapshot.evict();
                }
            });
        }
    }

    private Row load(long id) {
        return jdbc.sql(SELECT + " where h.id = :id").param("id", id).query(HoldService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("quality.hold.notFound", String.valueOf(id)));
    }

    private List<ItemRow> items(String where, Map<String, ?> params) {
        return jdbc.sql("""
                        select i.id, i.hold_id, i.target_type, i.target_id, i.target_code, i.material_id, i.status,
                            i.lot_quality_before, i.released_by, i.released_at, i.release_remark, i.disposition_id
                        from quality.hold_item i where """ + " " + where + " order by i.target_type, i.target_code")
                .params(params)
                .query((rs, n) -> new ItemRow(rs.getLong(1), rs.getLong(2), TargetType.valueOf(rs.getString(3)),
                        rs.getLong(4), rs.getString(5), (Long) rs.getObject(6), ItemStatus.valueOf(rs.getString(7)),
                        rs.getString(8), rs.getString(9), rs.getObject(10, OffsetDateTime.class), rs.getString(11),
                        (Long) rs.getObject(12)))
                .list();
    }

    private List<HoldItemView> itemViews(List<ItemRow> items) {
        Map<Long, UnitInfo> unitInfo = units.findByIds(items.stream().filter(i -> i.type() == TargetType.UNIT)
                .map(ItemRow::targetId).toList()).stream().collect(Collectors.toMap(UnitInfo::id, Function.identity()));
        Set<Long> batchIds = new java.util.HashSet<>();
        items.stream().filter(i -> i.type() == TargetType.BATCH).forEach(i -> batchIds.add(i.targetId()));
        unitInfo.values().forEach(u -> batchIds.add(u.batchId()));
        Map<Long, BatchSummary> batchInfo = batches.findAll(batchIds).stream()
                .collect(Collectors.toMap(BatchSummary::id, Function.identity()));
        Map<Long, LotInfo> lotInfo = stock.lots(items.stream().filter(i -> i.type() == TargetType.MATERIAL_LOT)
                .map(ItemRow::targetId).toList()).stream().collect(Collectors.toMap(LotInfo::id, Function.identity()));
        Map<Long, String> dispositionCodes = new HashMap<>();
        List<Long> dIds = items.stream().map(ItemRow::dispositionId).filter(java.util.Objects::nonNull).distinct()
                .toList();
        if (!dIds.isEmpty()) {
            jdbc.sql("select id, code from quality.disposition where id in (:ids)").param("ids", dIds)
                    .query((rs, i) -> dispositionCodes.put(rs.getLong(1), rs.getString(2))).list();
        }
        Map<Long, Optional<MaterialInfo>> materialCache = new HashMap<>();
        List<HoldItemView> list = new ArrayList<>();
        for (ItemRow i : items) {
            Optional<MaterialInfo> m = i.materialId() == null ? Optional.empty()
                    : materialCache.computeIfAbsent(i.materialId(), materials::findById);
            String state = null;
            String op = null;
            String batchCode = null;
            switch (i.type()) {
                case UNIT -> {
                    UnitInfo u = unitInfo.get(i.targetId());
                    if (u != null) {
                        state = u.state();
                        op = u.operationCode();
                        batchCode = Optional.ofNullable(batchInfo.get(u.batchId())).map(BatchSummary::code)
                                .orElse(null);
                    }
                }
                case BATCH -> {
                    BatchSummary b = batchInfo.get(i.targetId());
                    state = b == null ? null : b.status().name();
                    batchCode = i.targetCode();
                }
                case MATERIAL_LOT -> state = Optional.ofNullable(lotInfo.get(i.targetId()))
                        .map(l -> l.quality().name()).orElse(null);
                default -> {
                }
            }
            list.add(new HoldItemView(i.id(), i.type(), i.targetId(), i.targetCode(), i.materialId(),
                    m.map(MaterialInfo::code).orElse(null), m.map(MaterialInfo::name).orElse(null), i.status(),
                    state, op, batchCode, i.releasedBy(), i.releasedAt(), i.releaseRemark(), i.dispositionId(),
                    i.dispositionId() == null ? null : dispositionCodes.get(i.dispositionId())));
        }
        return list;
    }

    private HoldView view(Row r) {
        return new HoldView(r.id(), r.code(), r.status(), r.source(), r.reasonCode(),
                dictionaries.label(QualityDeclarations.HOLD_REASON, r.reasonCode()), r.description(),
                r.blockOperationId(), r.blockOperationCode(), r.scopeNote(), r.itemCount(), r.heldCount(),
                r.createdBy(), r.createdAt(), r.closedAt(), r.version());
    }

    private static final String SELECT = """
            select h.id, h.code, h.status, h.source, h.reason_code, h.description, h.block_operation_id,
                h.block_operation_code, h.scope_note, h.created_by, h.created_at, h.closed_at, h.version,
                (select count(*) from quality.hold_item i where i.hold_id = h.id),
                (select count(*) from quality.hold_item i where i.hold_id = h.id and i.status = 'HELD')
            from quality.hold h""";

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getLong(1), rs.getString(2), HoldStatus.valueOf(rs.getString(3)), rs.getString(4),
                rs.getString(5), rs.getString(6), (Long) rs.getObject(7), rs.getString(8), rs.getString(9),
                rs.getString(10), rs.getObject(11, OffsetDateTime.class), rs.getObject(12, OffsetDateTime.class),
                rs.getInt(13), rs.getInt(14), rs.getInt(15));
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
