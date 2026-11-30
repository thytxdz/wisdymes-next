package com.wisdytech.mes.execution.trace;

import com.wisdytech.mes.execution.trace.TraceModels.Certainty;
import com.wisdytech.mes.execution.trace.TraceModels.PassDetail;
import com.wisdytech.mes.execution.trace.TraceModels.RecallSummary;
import com.wisdytech.mes.execution.trace.TraceModels.TraceChild;
import com.wisdytech.mes.execution.trace.TraceModels.TraceInput;
import com.wisdytech.mes.execution.trace.TraceModels.TraceLotUse;
import com.wisdytech.mes.execution.trace.TraceModels.TraceMark;
import com.wisdytech.mes.execution.trace.TraceModels.TraceChar;
import com.wisdytech.mes.execution.trace.TraceModels.TraceEnv;
import com.wisdytech.mes.execution.trace.TraceModels.TraceRecipe;
import com.wisdytech.mes.execution.trace.TraceModels.TraceSnapshot;
import com.wisdytech.mes.masterdata.ProcessSpecs;
import com.wisdytech.mes.masterdata.ProcessSpecs.Limit;
import com.wisdytech.mes.masterdata.ProcessSpecs.ParamSpec;
import com.wisdytech.mes.masterdata.ProcessSpecs.StandardSpec;
import com.wisdytech.mes.execution.trace.TraceModels.TraceResult;
import com.wisdytech.mes.execution.trace.TraceModels.TraceRoute;
import com.wisdytech.mes.execution.trace.TraceModels.TraceStep;
import com.wisdytech.mes.execution.trace.TraceModels.TraceWip;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentPlacement;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.masterdata.OperationCatalog.OperationRef;
import com.wisdytech.mes.masterdata.PlantDirectory;
import com.wisdytech.mes.masterdata.ShiftCatalog;
import com.wisdytech.mes.masterdata.WorkforceDirectory;
import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.WorkOrderRoutes;
import com.wisdytech.mes.planning.WorkOrderSpecs;
import com.wisdytech.mes.planning.WorkOrderSpecs.SpecItem;
import com.wisdytech.mes.planning.WorkOrderSpecs.SpecSnapshot;
import com.wisdytech.mes.planning.WorkOrderRoutes.RouteStep;
import com.wisdytech.mes.planning.WorkOrderRoutes.WorkOrderRoute;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.production.MaterialLoadHistory;
import com.wisdytech.mes.production.MaterialLoadHistory.LoadWindow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 产品全流程追溯（2026-11-29，验证版；页面参照旧系统"产品全流程追溯"）。
 * <ul>
 *   <li>身份线索：谱系边 {@code execution.genealogy_edge}，从被查询的在制品向上找全部来源、向下找全部去向
 *       （不会从去向再反查兄弟），每个在制品带"确定程度"= 路径上最弱的一环，多条路径取最确定的；</li>
 *   <li>时间线索：原材料不逐颗记投料，按"设备 + 出站时间落在上料时间窗内"关联（生产管理的上料记录）；</li>
 *   <li>输入原材料批次号时做正查：这个批次上过料的设备、时间窗内出站的在制品，再向下找去向。</li>
 * </ul>
 */
@Service
public class TraceService {

    /** 一次追溯最多带出的在制品数，超出时截断并提示 */
    static final int MAX_UNITS = 3000;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final WorkOrderRoutes routes;
    private final BatchDirectory batches;
    private final OperationCatalog operations;
    private final EquipmentDirectory equipment;
    private final PlantDirectory plant;
    private final MaterialCatalog materials;
    private final ShiftCatalog shifts;
    private final WorkforceDirectory workforce;
    private final MaterialLoadHistory loads;
    private final ProcessSpecs processSpecs;
    private final WorkOrderSpecs specSnapshots;

    TraceService(JdbcClient jdbc, JsonMapper json, WorkOrderRoutes routes, BatchDirectory batches,
                 OperationCatalog operations, EquipmentDirectory equipment, PlantDirectory plant,
                 MaterialCatalog materials, ShiftCatalog shifts, WorkforceDirectory workforce,
                 MaterialLoadHistory loads, ProcessSpecs processSpecs,
                 WorkOrderSpecs specSnapshots) {
        this.jdbc = jdbc;
        this.json = json;
        this.routes = routes;
        this.batches = batches;
        this.operations = operations;
        this.equipment = equipment;
        this.plant = plant;
        this.materials = materials;
        this.shifts = shifts;
        this.workforce = workforce;
        this.loads = loads;
        this.processSpecs = processSpecs;
        this.specSnapshots = specSnapshots;
    }

    // ======================================================================
    // 追溯
    // ======================================================================

    public TraceResult trace(String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim();
        if (code.isEmpty()) {
            throw new BusinessException("execution.trace.codeRequired");
        }
        Optional<UnitRow> self = jdbc.sql(UNIT_SELECT + " where code = :c").param("c", code)
                .query(UnitRow.MAPPER).optional();

        Map<Long, Certainty> up = new HashMap<>();
        Map<Long, Certainty> down = new HashMap<>();
        Set<Long> selfIds = new HashSet<>();
        String kind;
        List<TraceLotUse> lotUses = List.of();
        boolean truncated;
        if (self.isPresent()) {
            kind = "UNIT";
            selfIds.add(self.get().id());
            truncated = walk(Set.of(self.get().id()), true, up);
            truncated |= walk(Set.of(self.get().id()), false, down);
        } else {
            List<LoadWindow> windows = loads.loadsOfLot(code);
            if (windows.isEmpty()) {
                return TraceResult.notFound(code);
            }
            kind = "LOT";
            lotUses = lotUses(windows);
            // 时间窗内在这些设备上出站的在制品，就是直接用了这个批次的
            Set<Long> direct = unitsMadeDuring(windows);
            direct.forEach(id -> down.put(id, Certainty.CONFIRMED));
            truncated = walk(direct, false, down);
        }
        up.keySet().removeAll(selfIds);
        down.keySet().removeAll(selfIds);

        Set<Long> all = new LinkedHashSet<>(selfIds);
        all.addAll(up.keySet());
        all.addAll(down.keySet());
        if (all.size() > MAX_UNITS) {
            truncated = true;
            all = all.stream().limit(MAX_UNITS).collect(Collectors.toCollection(LinkedHashSet::new));
        }
        Map<Long, UnitRow> units = unitRows(all);
        List<PassRow> passes = passRows(units.keySet());
        Set<Long> markedUnits = markedUnits(units.keySet());

        // 工单流程（快照）：过站记录和在制品上出现的工单
        Set<Long> woIds = new LinkedHashSet<>();
        passes.forEach(p -> woIds.add(p.workOrderId()));
        units.values().forEach(u -> woIds.add(u.workOrderId()));
        Map<Long, OffsetDateTime> firstIn = new HashMap<>();
        passes.forEach(p -> firstIn.merge(p.workOrderId(), p.inTime(), (a, b) -> a.isBefore(b) ? a : b));
        List<WorkOrderRoute> woRoutes = woIds.stream().map(routes::route).flatMap(Optional::stream)
                .sorted(Comparator.comparing((WorkOrderRoute r) -> firstIn.getOrDefault(r.workOrderId(),
                        OffsetDateTime.MAX)).thenComparing(WorkOrderRoute::code))
                .toList();

        Map<Long, OperationRef> ops = operations.refs().stream()
                .collect(Collectors.toMap(OperationRef::id, Function.identity()));
        Map<Long, String> eqCodes = equipmentCodes(passes.stream().map(PassRow::equipmentId).toList());
        Map<Long, String> lineNames = plant.lines().stream()
                .collect(Collectors.toMap(PlantDirectory.LineRef::id, PlantDirectory.LineRef::name));

        List<TraceRoute> routeList = new ArrayList<>();
        List<TraceStep> stepList = new ArrayList<>();
        Map<Long, List<PassRow>> passesByStep = passes.stream().collect(Collectors.groupingBy(PassRow::stepId));
        for (WorkOrderRoute r : woRoutes) {
            List<String> stepIds = new ArrayList<>();
            for (RouteStep s : r.steps()) {
                if (!"SEGMENT".equals(s.segmentKind())) {
                    continue;
                }
                stepIds.add(String.valueOf(s.id()));
                stepList.add(step(s, passesByStep.getOrDefault(s.id(), List.of()), selfIds, markedUnits, ops,
                        lineNames, units));
            }
            MaterialInfo m = materials.findById(r.materialId()).orElse(null);
            routeList.add(new TraceRoute(String.valueOf(r.workOrderId()), r.code(), m == null ? null : m.code(),
                    m == null ? null : m.name(), stepIds));
        }

        List<TraceWip> wips = passes.stream()
                .sorted(Comparator.comparing(PassRow::inTime))
                .map(p -> {
                    UnitRow u = units.get(p.unitId());
                    String relation = selfIds.contains(p.unitId()) ? "self" : up.containsKey(p.unitId()) ? "up" : "down";
                    Certainty c = selfIds.contains(p.unitId()) ? Certainty.CONFIRMED
                            : up.containsKey(p.unitId()) ? up.get(p.unitId()) : down.get(p.unitId());
                    return wip(p, u, relation, c, ops, eqCodes, markedUnits.contains(p.unitId()));
                })
                .toList();

        RecallSummary recall = down.isEmpty() ? null : recall(down, units, passes, ops);
        String productCode = null;
        String productName = null;
        if (self.isPresent()) {
            Optional<MaterialInfo> m = materials.findById(self.get().materialId());
            productCode = m.map(MaterialInfo::code).orElse(null);
            productName = m.map(MaterialInfo::name).orElse(null);
        } else if (!lotUses.isEmpty()) {
            productCode = lotUses.get(0).materialCode();
            productName = lotUses.get(0).materialName();
        }
        return new TraceResult(true, code, kind, productCode, productName, units.size(), truncated, up.size(),
                down.size(), routeList, stepList, wips, recall, lotUses);
    }

    /**
     * 沿谱系边找全部来源（upward）或全部去向。确定程度：路径上最弱的一环；多条路径取最确定的。
     *
     * @return 是否超过上限被截断
     */
    private boolean walk(Set<Long> seeds, boolean upward, Map<Long, Certainty> found) {
        Map<Long, Certainty> best = new HashMap<>();
        Deque<Long> queue = new ArrayDeque<>();
        for (Long s : seeds) {
            best.put(s, found.getOrDefault(s, Certainty.CONFIRMED));
            queue.add(s);
        }
        while (!queue.isEmpty()) {
            if (best.size() > MAX_UNITS) {
                found.putAll(best);
                return true;
            }
            List<Long> frontier = new ArrayList<>(queue);
            queue.clear();
            String sql = upward
                    ? "select child_unit_id, parent_unit_id, certainty from execution.genealogy_edge where child_unit_id in (:ids)"
                    : "select parent_unit_id, child_unit_id, certainty from execution.genealogy_edge where parent_unit_id in (:ids)";
            for (List<Long> chunk : chunks(frontier)) {
                List<Edge> edges = jdbc.sql(sql).param("ids", chunk)
                        .query((rs, i) -> new Edge(rs.getLong(1), rs.getLong(2), Certainty.valueOf(rs.getString(3))))
                        .list();
                for (Edge e : edges) {
                    Certainty via = weaker(best.get(e.from()), e.certainty());
                    Certainty old = best.get(e.to());
                    if (old == null || via.ordinal() < old.ordinal()) {
                        best.put(e.to(), via);
                        queue.add(e.to());
                    }
                }
            }
        }
        found.putAll(best);
        return false;
    }

    /** 两个确定程度里弱的那个：确定 < 可能 < 过渡（越往后越不确定） */
    private static Certainty weaker(Certainty a, Certainty b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    private Set<Long> unitsMadeDuring(List<LoadWindow> windows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (LoadWindow w : windows) {
            OffsetDateTime to = w.unloadedAt() == null ? OffsetDateTime.now() : w.unloadedAt();
            // 加工时段 [进站, 出站] 和上料时间窗有重叠就算用了（极卷这类长时间加工的，换料前后两批都算）
            ids.addAll(jdbc.sql("""
                            select distinct unit_id from execution.pass_record
                             where equipment_id in (:eq) and in_time < :to and coalesce(out_time, now()) > :from
                               and in_time >= :inFrom""")
                    .param("eq", w.equipmentIds()).param("from", w.loadedAt()).param("to", to)
                    // 过站记录按进站时间分区：进站最早不会早于上料前一天，用它裁掉旧分区
                    .param("inFrom", w.loadedAt().minusDays(1))
                    .query(Long.class).list());
        }
        return ids;
    }

    private TraceStep step(RouteStep s, List<PassRow> ps, Set<Long> selfIds, Set<Long> marked,
                           Map<Long, OperationRef> ops, Map<Long, String> lineNames, Map<Long, UnitRow> units) {
        OperationRef op = ops.get(s.operationId());
        boolean query = ps.stream().anyMatch(p -> selfIds.contains(p.unitId()));
        String status = query ? "query" : ps.isEmpty() ? "pending" : "done";
        int ok = (int) ps.stream().filter(p -> "OK".equals(p.result())).count();
        int ng = (int) ps.stream().filter(p -> "NG".equals(p.result())).count();
        BigDecimal qty = ps.stream().filter(p -> "OK".equals(p.result()))
                .map(p -> p.outQty() == null ? BigDecimal.ONE : p.outQty())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String uom = ps.stream().map(PassRow::uom).filter(StringUtils::hasText).findFirst().orElse("EA");
        List<String> lines = ps.stream().map(PassRow::lineId).filter(java.util.Objects::nonNull).distinct()
                .map(lineNames::get).filter(java.util.Objects::nonNull).toList();
        boolean marking = ps.stream().anyMatch(p -> marked.contains(p.unitId())
                && units.containsKey(p.unitId()));
        return new TraceStep(String.valueOf(s.id()), String.valueOf(s.workOrderId()), String.valueOf(s.operationId()),
                s.operationCode(), op == null ? Map.of() : op.names(), status, ps.size(), ok, ng, qty, uom, lines,
                marking);
    }

    private TraceWip wip(PassRow p, UnitRow u, String relation, Certainty c, Map<Long, OperationRef> ops,
                         Map<Long, String> eqCodes, boolean marking) {
        OperationRef op = ops.get(p.operationId());
        return new TraceWip(String.valueOf(p.id()), p.inTime(), String.valueOf(p.unitId()), p.unitCode(),
                String.valueOf(p.stepId()), op == null ? null : op.code(), relation, c,
                u == null ? null : u.state(), p.result(), p.ngCode(), p.outQty(), p.uom(),
                eqCodes.get(p.equipmentId()), p.outTime(), marking);
    }

    /** 下游影响范围：最下游的在制品（在找到的范围里没有再变成别的东西） */
    private RecallSummary recall(Map<Long, Certainty> down, Map<Long, UnitRow> units, List<PassRow> passes,
                                 Map<Long, OperationRef> ops) {
        Set<Long> parents = new HashSet<>();
        for (List<Long> chunk : chunks(new ArrayList<>(down.keySet()))) {
            parents.addAll(jdbc.sql("select distinct parent_unit_id from execution.genealogy_edge where parent_unit_id in (:ids)")
                    .param("ids", chunk).query(Long.class).list());
        }
        Map<Long, PassRow> lastPass = new HashMap<>();
        for (PassRow p : passes) {
            lastPass.merge(p.unitId(), p, (a, b) -> a.inTime().isAfter(b.inTime()) ? a : b);
        }
        int confirmed = 0;
        int possible = 0;
        int transition = 0;
        int inProcess = 0;
        int finished = 0;
        int scrapped = 0;
        Map<String, Integer> byOp = new TreeMap<>();
        for (Map.Entry<Long, Certainty> e : down.entrySet()) {
            if (parents.contains(e.getKey()) || !units.containsKey(e.getKey())) {
                continue;
            }
            switch (e.getValue()) {
                case CONFIRMED -> confirmed++;
                case POSSIBLE -> possible++;
                case TRANSITION -> transition++;
            }
            UnitRow u = units.get(e.getKey());
            switch (u.state()) {
                case "DONE" -> finished++;
                case "SCRAPPED" -> scrapped++;
                default -> inProcess++;
            }
            PassRow last = lastPass.get(e.getKey());
            if (last != null) {
                OperationRef op = ops.get(last.operationId());
                byOp.merge(op == null ? "?" : op.code(), 1, Integer::sum);
            }
        }
        return new RecallSummary(confirmed, possible, transition, inProcess, finished, scrapped, byOp);
    }

    private List<TraceLotUse> lotUses(List<LoadWindow> windows) {
        Set<Long> eqIds = windows.stream().flatMap(w -> w.equipmentIds().stream()).collect(Collectors.toSet());
        Map<Long, String> codes = equipmentCodes(eqIds);
        return windows.stream().map(w -> {
            Optional<MaterialInfo> m = materials.findById(w.materialId());
            return new TraceLotUse(w.pointCode(),
                    w.equipmentIds().stream().map(codes::get).filter(java.util.Objects::nonNull)
                            .collect(Collectors.joining(",")),
                    m.map(MaterialInfo::code).orElse(null), m.map(MaterialInfo::name).orElse(null), w.loadedQty(),
                    w.consumedQty(), m.map(MaterialInfo::unit).orElse(null), w.loadedAt(), w.unloadedAt());
        }).toList();
    }

    // ======================================================================
    // 节点详情
    // ======================================================================

    public PassDetail passDetail(long passId, OffsetDateTime inTime) {
        PassRow p = jdbc.sql(PASS_SELECT + " where id = :id and in_time = :t").param("id", passId).param("t", inTime)
                .query(PassRow.MAPPER).optional()
                .orElseThrow(() -> BusinessException.notFound("execution.trace.passNotFound"));
        UnitRow u = unitRows(Set.of(p.unitId())).get(p.unitId());
        Map<Long, OperationRef> ops = operations.refs().stream()
                .collect(Collectors.toMap(OperationRef::id, Function.identity()));
        Map<Long, String> eqCodes = equipmentCodes(List.of(p.equipmentId()));
        TraceWip wip = wip(p, u, "self", Certainty.CONFIRMED, ops, eqCodes, false);

        // 投入 1：在制品（谱系边，这道工序产生的那些）
        List<TraceInput> inputs = new ArrayList<>();
        jdbc.sql("""
                        select e.parent_code, e.relation, e.certainty, e.qty, e.uom, u.material_id, e.parent_unit_id,
                               e.occurred_at
                          from execution.genealogy_edge e join execution.unit u on u.id = e.parent_unit_id
                         where e.child_unit_id = :u and e.operation_id = :op
                         order by e.parent_code""")
                .param("u", p.unitId()).param("op", p.operationId())
                .query((rs, i) -> {
                    Optional<MaterialInfo> m = materials.findById(rs.getLong(6));
                    String srcOp = lastOperationCode(rs.getLong(7), ops);
                    return new TraceInput("WIP", rs.getString(1), null, m.map(MaterialInfo::code).orElse(null),
                            m.map(MaterialInfo::name).orElse(null), rs.getString(2),
                            Certainty.valueOf(rs.getString(3)), rs.getBigDecimal(4), rs.getString(5), srcOp, null,
                            null, rs.getObject(8, OffsetDateTime.class));
                }).list().forEach(inputs::add);

        // 投入 2：原材料。加工时段 [进站, 出站] 和上料时间窗有重叠的（还没出站时到现在为止）
        OffsetDateTime end = p.outTime() == null ? OffsetDateTime.now() : p.outTime();
        for (LoadWindow w : loads.loadsOnEquipment(List.of(p.equipmentId()), p.inTime(), end)) {
            Optional<MaterialInfo> m = materials.findById(w.materialId());
            inputs.add(new TraceInput("MATERIAL", w.lotNo(), String.valueOf(w.lotId()), m.map(MaterialInfo::code).orElse(null),
                    m.map(MaterialInfo::name).orElse(null), null, Certainty.CONFIRMED, null,
                    m.map(MaterialInfo::unit).orElse(null), null, w.pointCode(), w.loadedAt(), w.unloadedAt()));
        }

        List<TraceChild> outputs = jdbc.sql("""
                        select child_code, relation, certainty, operation_id, occurred_at
                          from execution.genealogy_edge where parent_unit_id = :u order by occurred_at, child_code""")
                .param("u", p.unitId())
                .query((rs, i) -> {
                    OperationRef op = ops.get(rs.getLong(4));
                    return new TraceChild(rs.getString(1), rs.getString(2), Certainty.valueOf(rs.getString(3)),
                            op == null ? null : op.code(), rs.getObject(5, OffsetDateTime.class));
                }).list();

        // 产品特性、过程特性：按工序参数的定义分类；上下限取工单物料现在生效的工艺标准
        Optional<WorkOrderRoute> woRoute = routes.route(p.workOrderId());
        long woMaterial = woRoute.map(WorkOrderRoute::materialId).orElse(0L);
        List<ParamSpec> specs = processSpecs.operationParams(p.operationId());
        // 过站时记了工单工艺快照的版本：上下限、设定值都取那个版本；没记（以前的过站）时退回主数据现在生效的版本
        Optional<SpecSnapshot> spec = p.specRevision() == null ? Optional.empty()
                : specSnapshots.snapshot(p.workOrderId(), p.specRevision(), p.operationId());
        Map<Long, Limit> snapLimits = new HashMap<>();
        spec.ifPresent(sp -> sp.limits().forEach(it -> snapLimits.put(it.paramId(),
                new Limit(it.lower(), it.target(), it.upper(), it.targetText()))));
        Optional<StandardSpec> standard = spec.isPresent()
                ? Optional.of(new StandardSpec(0, sp(spec).standardRevision(), null, snapLimits))
                : processSpecs.activeStandard(woMaterial);
        Map<String, String> values = new LinkedHashMap<>();
        if (StringUtils.hasText(p.params())) {
            JsonNode node = json.readTree(p.params());
            node.properties().forEach(e -> values.put(e.getKey(),
                    e.getValue().isValueNode() ? e.getValue().asString() : e.getValue().toString()));
        }
        List<TraceChar> productChars = new ArrayList<>();
        List<TraceChar> processChars = new ArrayList<>();
        List<TraceChar> sampled = new ArrayList<>();
        Set<String> known = new HashSet<>();
        for (ParamSpec ps : specs) {
            known.add(ps.code());
            if ("SETTING".equals(ps.type())) {
                continue;
            }
            Limit limit = standard.map(st -> st.limits().get(ps.id())).orElse(null);
            String value = values.get(ps.code());
            TraceChar c = new TraceChar(ps.code(), ps.names(), ps.unit(), value,
                    limit == null ? null : limit.lower(), limit == null ? null : limit.target(),
                    limit == null ? null : limit.upper(), judge(value, limit), ps.special(), ps.collectMode(), true);
            if ("SAMPLED".equals(ps.collectMode())) {
                sampled.add(c);
            } else if ("PRODUCT".equals(ps.type())) {
                productChars.add(c);
            } else {
                processChars.add(c);
            }
        }
        // 设备报了、但工序参数里没定义的：原样放在产品特性里，提醒补主数据
        values.forEach((k, v) -> {
            if (!known.contains(k)) {
                productChars.add(new TraceChar(k, Map.of(), null, v, null, null, null, null, false, null, false));
            }
        });

        // 环境区（"环"）
        TraceEnv env = processSpecs.envZoneOfStation(p.stationId(), p.inTime())
                .map(z -> new TraceEnv(z.code(), z.name(), z.temperatureMin(), z.temperatureMax(), z.humidityMin(),
                        z.humidityMax(), z.dewPointMin(), z.dewPointMax(), z.particleMax()))
                .orElse(null);

        // 工艺快照（"法"）：过站时还没记工艺标准和配方的版本，先显示现在生效的版本（versionAtPass = false）
        List<TraceRecipe> recipes;
        if (spec.isPresent()) {
            Map<String, List<SpecItem>> groups = new LinkedHashMap<>();
            sp(spec).settings().forEach(it -> groups.computeIfAbsent(it.recipeType() + "|" + it.recipeRevision() + "|"
                    + it.equipmentModelCode() + "|" + it.equipmentRecipeCode(), k -> new ArrayList<>()).add(it));
            recipes = groups.values().stream().map(items -> {
                SpecItem h = items.get(0);
                return new TraceRecipe(h.recipeType(), h.recipeRevision(), null, h.equipmentRecipeCode(),
                        h.equipmentModelCode(), items.stream().map(it -> new TraceChar(it.paramCode(), it.names(),
                        it.unit(), it.targetText(), it.lower(), it.target(), it.upper(), null, false, null, true))
                        .toList());
            }).toList();
        } else {
            recipes = processSpecs.activeRecipes(woMaterial, p.operationId()).stream()
                    .map(r -> new TraceRecipe(r.recipeType(), r.revision(),
                            r.effectiveDate() == null ? null : r.effectiveDate().toString(), r.equipmentRecipeCode(),
                            r.equipmentModelCode(), r.settings().stream()
                            .map(st -> new TraceChar(st.code(), st.names(), st.unit(), st.targetText(), st.lower(),
                                    st.target(), st.upper(), null, false, null, true))
                            .toList()))
                    .toList();
        }
        TraceSnapshot snapshot = new TraceSnapshot(woRoute.map(WorkOrderRoute::code).orElse(null),
                woRoute.map(WorkOrderRoute::routeRevision).orElse(null),
                woRoute.map(WorkOrderRoute::bomRevision).orElse(null),
                standard.map(StandardSpec::revision).orElse(null),
                standard.map(st -> st.effectiveDate() == null ? null : st.effectiveDate().toString()).orElse(null),
                recipes, spec.isPresent(), p.specRevision(), spec.map(SpecSnapshot::active).orElse(false),
                spec.map(SpecSnapshot::reason).orElse(null), spec.map(SpecSnapshot::createdBy).orElse(null),
                spec.map(SpecSnapshot::createdAt).orElse(null));
        List<TraceMark> marks = marks(p.unitId(), ops);

        String batchCode = batches.findAll(List.of(p.batchId())).stream().findFirst()
                .map(BatchDirectory.BatchSummary::code).orElse(null);
        String woCode = woRoute.map(WorkOrderRoute::code).orElse(null);
        String shiftCode = p.shiftId() == null ? null : shifts.enabled().stream()
                .filter(s -> s.id() == p.shiftId()).map(ShiftCatalog.ShiftSlot::code).findFirst().orElse(null);
        String operator = p.operatorId() == null ? null : workforce.findEmployees(List.of(p.operatorId())).stream()
                .findFirst().map(e -> e.employeeNo() + " " + e.name()).orElse(null);
        String lineName = p.lineId() == null ? null : plant.lines().stream().filter(l -> l.id() == p.lineId())
                .map(PlantDirectory.LineRef::name).findFirst().orElse(null);
        return new PassDetail(wip, woCode, batchCode, String.valueOf(p.productionDay()), shiftCode, operator,
                lineName, inputs, productChars, processChars, sampled, env, snapshot, marks, outputs);
    }

    private static SpecSnapshot sp(Optional<SpecSnapshot> spec) {
        return spec.orElseThrow();
    }

    /** 数字值且有上下限时判定 OK / NG；其他情况不判定 */
    static String judge(String value, Limit limit) {
        if (value == null || limit == null || (limit.lower() == null && limit.upper() == null)) {
            return null;
        }
        BigDecimal v;
        try {
            v = new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        boolean ok = (limit.lower() == null || v.compareTo(limit.lower()) >= 0)
                && (limit.upper() == null || v.compareTo(limit.upper()) <= 0);
        return ok ? "OK" : "NG";
    }

    private String lastOperationCode(long unitId, Map<Long, OperationRef> ops) {
        return jdbc.sql("select operation_id from execution.pass_record where unit_id = :u order by in_time desc limit 1")
                .param("u", unitId).query(Long.class).optional()
                .map(ops::get).map(OperationRef::code).orElse(null);
    }

    private List<TraceMark> marks(long unitId, Map<Long, OperationRef> ops) {
        List<Object[]> rows = jdbc.sql("""
                        select defect_code, operation_id, equipment_id, position_m, length_mm, marked_at, removed_at,
                               removed_operation_id, removed_unit_code, waste_qty, waste_uom
                          from execution.defect_mark where unit_id = :u order by position_m""")
                .param("u", unitId)
                .query((rs, i) -> new Object[]{rs.getString(1), rs.getLong(2), rs.getObject(3, Long.class),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getObject(6, OffsetDateTime.class),
                        rs.getObject(7, OffsetDateTime.class), rs.getObject(8, Long.class), rs.getString(9),
                        rs.getBigDecimal(10), rs.getString(11)})
                .list();
        Map<Long, String> codes = equipmentCodes(rows.stream().map(r -> (Long) r[2])
                .filter(java.util.Objects::nonNull).toList());
        return rows.stream().map(r -> {
            OperationRef op = ops.get((Long) r[1]);
            OperationRef rop = r[7] == null ? null : ops.get((Long) r[7]);
            return new TraceMark((String) r[0], op == null ? null : op.code(), codes.get((Long) r[2]),
                    (BigDecimal) r[3], (BigDecimal) r[4], (OffsetDateTime) r[5], (OffsetDateTime) r[6],
                    rop == null ? null : rop.code(), (String) r[8], (BigDecimal) r[9], (String) r[10]);
        }).toList();
    }

    // ======================================================================
    // 读表
    // ======================================================================

    private static final String UNIT_SELECT = """
            select id, code, material_id, work_order_id, state, qty, uom, created_at from execution.unit""";

    private static final String PASS_SELECT = """
            select id, in_time, unit_id, unit_code, work_order_id, batch_id, step_id, operation_id, line_id,
                   equipment_id, production_day, shift_id, out_time, result, ng_code, params::text, out_qty, uom,
                   operator_id, station_id, spec_revision
              from execution.pass_record""";

    private Map<Long, UnitRow> unitRows(Collection<Long> ids) {
        Map<Long, UnitRow> map = new LinkedHashMap<>();
        for (List<Long> chunk : chunks(new ArrayList<>(ids))) {
            jdbc.sql(UNIT_SELECT + " where id in (:ids)").param("ids", chunk).query(UnitRow.MAPPER).list()
                    .forEach(u -> map.put(u.id(), u));
        }
        return map;
    }

    private List<PassRow> passRows(Collection<Long> unitIds) {
        List<PassRow> list = new ArrayList<>();
        for (List<Long> chunk : chunks(new ArrayList<>(unitIds))) {
            list.addAll(jdbc.sql(PASS_SELECT + " where unit_id in (:ids)").param("ids", chunk)
                    .query(PassRow.MAPPER).list());
        }
        return list;
    }

    private Set<Long> markedUnits(Collection<Long> unitIds) {
        Set<Long> set = new HashSet<>();
        for (List<Long> chunk : chunks(new ArrayList<>(unitIds))) {
            set.addAll(jdbc.sql("select distinct unit_id from execution.defect_mark where unit_id in (:ids)")
                    .param("ids", chunk).query(Long.class).list());
        }
        return set;
    }

    private Map<Long, String> equipmentCodes(Collection<Long> ids) {
        Set<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        if (distinct.isEmpty()) {
            return Map.of();
        }
        return equipment.findByIds(distinct).stream()
                .collect(Collectors.toMap(EquipmentPlacement::id, EquipmentPlacement::code));
    }

    private static List<List<Long>> chunks(List<Long> ids) {
        List<List<Long>> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += 1000) {
            out.add(ids.subList(i, Math.min(ids.size(), i + 1000)));
        }
        return out;
    }

    private record Edge(long from, long to, Certainty certainty) {
    }

    record UnitRow(long id, String code, long materialId, long workOrderId, String state, BigDecimal qty, String uom,
                   OffsetDateTime createdAt) {
        static final org.springframework.jdbc.core.RowMapper<UnitRow> MAPPER = (rs, i) -> new UnitRow(rs.getLong(1),
                rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getString(5), rs.getBigDecimal(6), rs.getString(7),
                rs.getObject(8, OffsetDateTime.class));
    }

    record PassRow(long id, OffsetDateTime inTime, long unitId, String unitCode, long workOrderId, long batchId,
                   long stepId, long operationId, Long lineId, long equipmentId, java.time.LocalDate productionDay,
                   Long shiftId, OffsetDateTime outTime, String result, String ngCode, String params,
                   BigDecimal outQty, String uom, Long operatorId, long stationId,
                   Integer specRevision) {
        static final org.springframework.jdbc.core.RowMapper<PassRow> MAPPER = (rs, i) -> new PassRow(rs.getLong(1),
                rs.getObject(2, OffsetDateTime.class), rs.getLong(3), rs.getString(4), rs.getLong(5), rs.getLong(6),
                rs.getLong(7), rs.getLong(8), rs.getObject(9, Long.class), rs.getLong(10),
                rs.getObject(11, java.time.LocalDate.class), rs.getObject(12, Long.class),
                rs.getObject(13, OffsetDateTime.class), rs.getString(14), rs.getString(15), rs.getString(16),
                rs.getBigDecimal(17), rs.getString(18), rs.getObject(19, Long.class), rs.getLong(20),
                rs.getObject(21, Integer.class));
    }
}
