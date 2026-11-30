package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.masterdata.ProductDefinitions.BomDefinition;
import com.wisdytech.mes.masterdata.ProductDefinitions.BomLine;
import com.wisdytech.mes.masterdata.ProductDefinitions.RouteDefinition;
import com.wisdytech.mes.masterdata.ProductDefinitions.RouteSegment;
import com.wisdytech.mes.masterdata.ProductDefinitions.RouteStep;
import com.wisdytech.mes.masterdata.ProductDefinitions.RouteSummary;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.planning.order.OrderDtos.ProductRef;
import com.wisdytech.mes.planning.order.OrderDtos.ReleaseNode;
import com.wisdytech.mes.planning.order.OrderDtos.RouteOption;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 订单下达（2026-11-24 决策）：按 BOM 层级拆工单、冻结 BOM 和工艺流程快照；批次的计划数量和工序计划也在这里算。
 * <ul>
 *   <li>从订单产品开始，按"当前使用"的 BOM 一层层往下展开，BOM 里的每个半成品（类型 PRODUCT）拆成一个下层工单；
 *       用户可以把某个半成品节点排除（例如极卷按库存备货），它下面的节点一起去掉；</li>
 *   <li>需求量 = 工单数量 ÷ BOM 基本数量 × 标准用量 + 固定损耗（每张工单一次）；下层工单数量 = 需求量换算成它的基本单位；</li>
 *   <li>每个工单选一个已启用的工艺流程版本（默认最新的），没有就不能下达；没有 BOM 只提示；</li>
 *   <li>工单号 = 订单号-序号（按 BOM 树从上往下的顺序）。</li>
 * </ul>
 */
@Component
class ReleaseEngine {

    static final MathContext MATH = MathContext.DECIMAL64;
    private static final int MAX_DEPTH = 10;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PlanningQueries q;
    private final MessageSource messages;
    private final WorkOrderSpecService specs;

    ReleaseEngine(PlanningQueries q, MessageSource messages, WorkOrderSpecService specs) {
        this.specs = specs;
        this.q = q;
        this.messages = messages;
    }

    /** BOM 树上的一个节点 = 下达后的一个工单 */
    static final class Node {
        final String path;
        final String parentPath;
        final int level;
        final MaterialInfo material;
        final BigDecimal quantity;
        final BomDefinition bom;
        final List<RouteSummary> routes;
        RouteDefinition route;
        final List<String> problems = new ArrayList<>();
        /** BOM 行的需求量（行上的单位），和 bom.lines() 一一对应 */
        final List<BigDecimal> required = new ArrayList<>();
        /** BOM 行展开出来的下层节点 path（不是半成品或被排除时为 null） */
        final List<String> childPaths = new ArrayList<>();

        Node(String path, String parentPath, int level, MaterialInfo material, BigDecimal quantity, BomDefinition bom,
             List<RouteSummary> routes) {
            this.path = path;
            this.parentPath = parentPath;
            this.level = level;
            this.material = material;
            this.quantity = quantity;
            this.bom = bom;
            this.routes = routes;
        }
    }

    // ---------- 展开 ----------

    /**
     * 展开订单产品的 BOM 树。
     *
     * @param explode 为假时只做顶层（不属于订单的工单：下层由 ERP 另外下发）
     */
    List<Node> explode(long productId, BigDecimal quantity, Map<String, Long> chosenRoutes, Set<String> excluded,
                       boolean explode) {
        MaterialInfo product = q.materialCatalog().findById(productId)
                .orElseThrow(() -> BusinessException.notFound("planning.productNotFound", String.valueOf(productId)));
        List<Node> nodes = new ArrayList<>();
        visit(product, quantity, "0", null, 1, chosenRoutes, excluded == null ? Set.of() : excluded, explode,
                new HashSet<>(), nodes);
        return nodes;
    }

    private void visit(MaterialInfo material, BigDecimal quantity, String path, String parentPath, int level,
                       Map<String, Long> chosenRoutes, Set<String> excluded, boolean explode, Set<Long> ancestors,
                       List<Node> nodes) {
        BomDefinition bom = q.definitions().currentBom(material.id()).orElse(null);
        List<RouteSummary> routes = q.definitions().activeRoutes(material.id());
        Node node = new Node(path, parentPath, level, material, quantity, bom, routes);
        nodes.add(node);
        if (!material.isReferenceable()) {
            node.problems.add(msg("planning.release.materialNotActive", material.code()));
        }
        Long chosen = chosenRoutes == null ? null : chosenRoutes.get(path);
        if (routes.isEmpty()) {
            node.problems.add(msg("planning.release.noRoute", material.code()));
        } else if (chosen != null && routes.stream().noneMatch(r -> r.id() == chosen)) {
            node.problems.add(msg("planning.release.routeInvalid", material.code()));
        } else {
            long routeId = chosen != null ? chosen : routes.getFirst().id();
            node.route = q.definitions().route(routeId).orElse(null);
            if (node.route == null || node.route.segments().stream().allMatch(s -> s.steps().isEmpty())) {
                node.problems.add(msg("planning.release.routeEmpty", material.code()));
            }
        }
        if (bom == null) {
            return;
        }
        BigDecimal base = toBase(material, bom.baseQuantity(), bom.baseUnit(), node);
        Set<Long> next = new HashSet<>(ancestors);
        next.add(material.id());
        for (int i = 0; i < bom.lines().size(); i++) {
            BomLine line = bom.lines().get(i);
            BigDecimal required = null;
            if (base != null && line.standardQuantity() != null) {
                required = quantity.divide(base, MATH).multiply(line.standardQuantity(), MATH);
                if (line.fixedLoss() != null) {
                    required = required.add(line.fixedLoss());
                }
                required = round(required);
            }
            node.required.add(required);
            String childPath = path + "." + i;
            boolean semi = "PRODUCT".equals(line.materialType()) && line.materialId() != material.id();
            if (!explode || !semi || excluded.contains(childPath)) {
                node.childPaths.add(null);
                continue;
            }
            if (next.contains(line.materialId()) || level >= MAX_DEPTH) {
                node.problems.add(msg("planning.release.bomCycle", line.materialCode()));
                node.childPaths.add(null);
                continue;
            }
            MaterialInfo child = q.materialCatalog().findById(line.materialId()).orElse(null);
            if (child == null || required == null) {
                node.problems.add(msg("planning.release.lineQuantityMissing", line.materialCode()));
                node.childPaths.add(null);
                continue;
            }
            BigDecimal childQty = toBase(child, required, line.unit(), node);
            if (childQty == null) {
                node.childPaths.add(null);
                continue;
            }
            node.childPaths.add(childPath);
            visit(child, round(childQty), childPath, path, level + 1, chosenRoutes, excluded, true, next, nodes);
        }
    }

    private BigDecimal toBase(MaterialInfo material, BigDecimal quantity, String unit, Node node) {
        if (unit == null || unit.equals(material.unit())) {
            return quantity;
        }
        try {
            return q.materialCatalog().toBaseQuantity(material.code(), quantity, unit);
        } catch (BusinessException e) {
            node.problems.add(msg("planning.release.unitNotConvertible", material.code(), unit,
                    material.unit()));
            return null;
        }
    }

    List<ReleaseNode> preview(List<Node> nodes) {
        return nodes.stream().map(n -> new ReleaseNode(n.path, n.level,
                        new ProductRef(n.material.id(), n.material.code(), n.material.name(), n.material.spec(),
                                n.material.unit()),
                        n.quantity, n.material.unit(), n.bom == null ? null : n.bom.revision(),
                        n.routes.stream().map(r -> new RouteOption(r.id(), r.revision(), r.names())).toList(),
                        List.copyOf(n.problems)))
                .toList();
    }

    /** 有任何问题就不能下达，把第一个问题报出来 */
    static void requireNoProblems(List<Node> nodes) {
        for (Node n : nodes) {
            if (!n.problems.isEmpty()) {
                throw new BusinessException("planning.release.blocked", n.material.code(), n.problems.getFirst());
            }
        }
    }

    // ---------- 写工单和快照 ----------

    /**
     * 把节点写成工单（按 path 顺序），返回 path → 工单 ID。
     *
     * @param orderId 为空时是不属于订单的工单（只有一个节点），code 就是工单号
     */
    Map<String, Long> writeWorkOrders(Long orderId, String code, List<Node> nodes, LocalDate planStart,
                                      LocalDate planEnd, String user) {
        Map<String, Long> ids = new LinkedHashMap<>();
        int seq = 0;
        for (Node n : nodes) {
            seq++;
            String woCode = orderId == null ? code : code + "-" + seq;
            Long parentId = n.parentPath == null ? null : ids.get(n.parentPath);
            long id = q.jdbc().sql("""
                            insert into planning.work_order (code, order_id, parent_id, seq, bom_level, material_id,
                                quantity, unit, bom_id, bom_revision, route_id, route_revision, plan_start, plan_end,
                                status, released_by, released_at, created_by, created_at, updated_by, updated_at)
                            values (:code, :order, :parent, :seq, :level, :material, :qty, :unit, :bom, :bomRev,
                                :route, :routeRev, :start, :end, 'RELEASED', :u, now(), :u, now(), :u, now())
                            returning id""")
                    .param("code", woCode).param("order", orderId).param("parent", parentId).param("seq", seq)
                    .param("level", n.level).param("material", n.material.id()).param("qty", n.quantity)
                    .param("unit", n.material.unit()).param("bom", n.bom == null ? null : n.bom.id())
                    .param("bomRev", n.bom == null ? null : n.bom.revision())
                    .param("route", n.route.id()).param("routeRev", n.route.revision())
                    .param("start", planStart).param("end", planEnd).param("u", user)
                    .query(Long.class).single();
            ids.put(n.path, id);
        }
        for (Node n : nodes) {
            writeSnapshot(ids.get(n.path), n, ids);
        }
        return ids;
    }

    /** 不属于订单的工单下达：工单已经存在，只写快照 */
    void writeSnapshot(long workOrderId, Node n, Map<String, Long> ids) {
        // 工艺快照 v1：工艺标准（产品特性上下限）和配方（设备设定）从主数据复制（2026-11-29）
        java.util.Set<Long> ops = new java.util.LinkedHashSet<>();
        n.route.segments().forEach(seg -> seg.steps().forEach(st -> ops.add(st.operationId())));
        specs.createInitial(workOrderId, n.material.id(), ops, com.wisdytech.mes.platform.CurrentUser.username());
        if (n.bom != null) {
            for (int i = 0; i < n.bom.lines().size(); i++) {
                BomLine line = n.bom.lines().get(i);
                String child = n.childPaths.get(i);
                q.jdbc().sql("""
                                insert into planning.work_order_bom (work_order_id, line_no, operation_id,
                                    operation_code, material_id, material_code, material_name, material_type, quantity,
                                    unit, process_loss, operational_loss, fixed_loss, standard_quantity,
                                    required_quantity, allow_mix, alternates, child_work_order_id)
                                values (:wo, :line, :op, :opCode, :m, :mCode, :mName, :mType, :qty, :unit, :pl, :ol, :fl,
                                    :std, :req, :mix, cast(:alts as jsonb), :child)""")
                        .param("wo", workOrderId).param("line", line.lineNo()).param("op", line.operationId())
                        .param("opCode", line.operationCode()).param("m", line.materialId())
                        .param("mCode", line.materialCode()).param("mName", line.materialName())
                        .param("mType", line.materialType()).param("qty", line.quantity()).param("unit", line.unit())
                        .param("pl", line.processLoss()).param("ol", line.operationalLoss())
                        .param("fl", line.fixedLoss()).param("std", line.standardQuantity())
                        .param("req", n.required.get(i)).param("mix", line.allowMix())
                        .param("alts", q.toJson(line.alternates()))
                        .param("child", child == null ? null : ids.get(child))
                        .update();
            }
        }
        int segmentNo = 0;
        for (RouteSegment segment : n.route.segments()) {
            segmentNo++;
            for (RouteStep step : segment.steps()) {
                q.jdbc().sql("""
                                insert into planning.work_order_step (work_order_id, segment_id, segment_kind,
                                    segment_no, next_segment_id, output_material_id, line_ids, seq, operation_id,
                                    operation_code, operation_names, yield_percent, wip_unit, semi_unit, semi_factor,
                                    finished_unit, finished_factor, max_refeeds)
                                values (:wo, :seg, :kind, :segNo, :next, :out, cast(:lines as jsonb), :seq, :op, :opCode,
                                    cast(:names as jsonb), :yield, :wip, :semi, :semiF, :fin, :finF, :refeeds)""")
                        .param("wo", workOrderId).param("seg", segment.id()).param("kind", segment.kind())
                        .param("segNo", segmentNo).param("next", segment.nextSegmentId())
                        .param("out", segment.outputMaterialId()).param("lines", q.toJson(segment.lineIds()))
                        .param("seq", step.seq()).param("op", step.operationId()).param("opCode", step.operationCode())
                        .param("names", q.toJson(step.operationNames())).param("yield", step.yieldPercent())
                        .param("wip", step.wipUnit()).param("semi", step.semiUnit()).param("semiF", step.semiFactor())
                        .param("fin", step.finishedUnit()).param("finF", step.finishedFactor())
                        .param("refeeds", step.maxRefeeds())
                        .update();
            }
        }
    }

    /** 删掉工单的快照、批次计划和工单本身（撤回时用，删干净不留孤儿数据） */
    void deleteWorkOrders(List<Long> workOrderIds, boolean keepWorkOrders) {
        if (workOrderIds.isEmpty()) {
            return;
        }
        q.jdbc().sql("delete from planning.batch_step_plan where work_order_id in (:ids)").param("ids", workOrderIds)
                .update();
        q.jdbc().sql("delete from planning.batch_work_order where work_order_id in (:ids)").param("ids", workOrderIds)
                .update();
        q.jdbc().sql("delete from planning.work_order_bom where work_order_id in (:ids)").param("ids", workOrderIds)
                .update();
        q.jdbc().sql("delete from planning.work_order_step where work_order_id in (:ids)").param("ids", workOrderIds)
                .update();
        // 工艺快照的版本（内容随版本级联删除）
        q.jdbc().sql("delete from planning.work_order_spec_revision where work_order_id in (:ids)")
                .param("ids", workOrderIds).update();
        if (!keepWorkOrders) {
            q.jdbc().sql("update planning.work_order set parent_id = null where id in (:ids)")
                    .param("ids", workOrderIds).update();
            q.jdbc().sql("delete from planning.work_order where id in (:ids)").param("ids", workOrderIds).update();
        }
    }

    // ---------- 批次计划 ----------

    private record Step(long id, long workOrderId, long segmentId, String kind, int segmentNo, Long nextSegmentId,
                        int seq, long operationId, BigDecimal yield, String wipUnit, String semiUnit,
                        BigDecimal semiFactor, String finishedUnit, BigDecimal finishedFactor) {
    }

    private record Wo(long id, Long parentId, BigDecimal quantity, String unit) {
    }

    /**
     * 重新算一个订单（或一个不属于订单的工单）下全部批次的"批次 × 工单"数量和工序计划。
     * <ul>
     *   <li>普通批次：每个工单的数量 = 批次数量 × 工单数量 ÷ 订单数量；</li>
     *   <li>裂变批次：只有起始工序所在的工单（从起始工序开始的步骤）和它上面各层工单；
     *       父批次在这些步骤上的目标减去子批次的，在上面各层工单的数量也减去子批次的；</li>
     *   <li>工序目标合格产出 = 工单数量 ÷ 后面各步合格率的乘积，再按工艺流程的单位折算成在制品单位。</li>
     * </ul>
     */
    void replan(Long orderId, Long workOrderId) {
        List<Wo> wos;
        BigDecimal ownerQty;
        if (orderId != null) {
            wos = q.jdbc().sql("""
                            select id, parent_id, quantity, unit from planning.work_order
                            where order_id = :id and not deleted order by seq""")
                    .param("id", orderId)
                    .query((rs, i) -> new Wo(rs.getLong(1), (Long) rs.getObject(2), rs.getBigDecimal(3), rs.getString(4)))
                    .list();
            ownerQty = q.order(orderId).quantity();
        } else {
            PlanningQueries.WorkOrderRow w = q.workOrder(workOrderId);
            wos = List.of(new Wo(w.id(), null, w.quantity(), w.unit()));
            ownerQty = w.quantity();
        }
        List<PlanningQueries.BatchRow> batches = q.batchesOf(orderId, workOrderId);
        List<Long> batchIds = batches.stream().map(PlanningQueries.BatchRow::id).toList();
        if (!batchIds.isEmpty()) {
            q.jdbc().sql("delete from planning.batch_step_plan where batch_id in (:ids)").param("ids", batchIds).update();
            q.jdbc().sql("delete from planning.batch_work_order where batch_id in (:ids)").param("ids", batchIds).update();
        }
        if (wos.isEmpty() || batches.isEmpty()) {
            return;
        }
        Map<Long, List<Step>> steps = new HashMap<>();
        q.jdbc().sql("""
                        select id, work_order_id, segment_id, segment_kind, segment_no, next_segment_id, seq, operation_id,
                               yield_percent, wip_unit, semi_unit, semi_factor, finished_unit, finished_factor
                        from planning.work_order_step where work_order_id in (:ids) order by segment_no, seq""")
                .param("ids", wos.stream().map(Wo::id).toList())
                .query((rs, i) -> steps.computeIfAbsent(rs.getLong(2), k -> new ArrayList<>())
                        .add(new Step(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getInt(5),
                                (Long) rs.getObject(6), rs.getInt(7), rs.getLong(8), rs.getBigDecimal(9),
                                rs.getString(10), rs.getString(11), rs.getBigDecimal(12), rs.getString(13),
                                rs.getBigDecimal(14))))
                .list();
        Map<Long, Wo> woById = new HashMap<>();
        wos.forEach(w -> woById.put(w.id(), w));

        // 每个批次：工单 → 数量；工序 → 目标（在制品单位）
        Map<Long, Map<Long, BigDecimal>> woQty = new LinkedHashMap<>();
        Map<Long, Map<Long, BigDecimal>> stepQty = new HashMap<>();
        Map<Long, Map<Long, String>> stepUnit = new HashMap<>();
        for (PlanningQueries.BatchRow b : batches) {
            Map<Long, BigDecimal> perWo = new LinkedHashMap<>();
            Map<Long, Step> fromStep = new HashMap<>();
            if (b.parentId() == null) {
                for (Wo w : wos) {
                    perWo.put(w.id(), round(b.quantity().multiply(w.quantity(), MATH).divide(ownerQty, MATH)));
                }
            } else {
                // 起始工序所在的工单和它上面各层
                Step start = null;
                for (Wo w : wos) {
                    for (Step s : steps.getOrDefault(w.id(), List.of())) {
                        if (s.operationId() == b.startOperationId() && "SEGMENT".equals(s.kind())) {
                            start = s;
                        }
                    }
                }
                if (start == null) {
                    continue;
                }
                fromStep.put(start.workOrderId(), start);
                for (Long id = start.workOrderId(); id != null; id = woById.get(id).parentId()) {
                    Wo w = woById.get(id);
                    perWo.put(w.id(), round(b.quantity().multiply(w.quantity(), MATH).divide(ownerQty, MATH)));
                }
            }
            woQty.put(b.id(), perWo);
            Map<Long, BigDecimal> targets = new HashMap<>();
            Map<Long, String> units = new HashMap<>();
            for (Map.Entry<Long, BigDecimal> e : perWo.entrySet()) {
                Wo w = woById.get(e.getKey());
                targets(steps.getOrDefault(w.id(), List.of()), e.getValue(), w.unit(), fromStep.get(w.id()), targets,
                        units);
            }
            stepQty.put(b.id(), targets);
            stepUnit.put(b.id(), units);
        }
        // 父批次减去子批次（子批次的子批次在算子批次时已经减过）
        for (PlanningQueries.BatchRow b : batches) {
            if (b.parentId() == null || !woQty.containsKey(b.parentId()) || !woQty.containsKey(b.id())) {
                continue;
            }
            Map<Long, BigDecimal> parentWo = woQty.get(b.parentId());
            for (Map.Entry<Long, BigDecimal> e : woQty.get(b.id()).entrySet()) {
                boolean startWo = steps.getOrDefault(e.getKey(), List.of()).stream()
                        .anyMatch(s -> s.operationId() == b.startOperationId());
                if (!startWo) {
                    parentWo.computeIfPresent(e.getKey(), (k, v) -> v.subtract(e.getValue()).max(BigDecimal.ZERO));
                }
            }
            Map<Long, BigDecimal> parentSteps = stepQty.get(b.parentId());
            stepQty.get(b.id()).forEach((stepId, qty) ->
                    parentSteps.computeIfPresent(stepId, (k, v) -> v.subtract(qty).max(BigDecimal.ZERO)));
        }
        for (PlanningQueries.BatchRow b : batches) {
            Map<Long, BigDecimal> perWo = woQty.get(b.id());
            if (perWo == null) {
                continue;
            }
            perWo.forEach((wo, qty) -> q.jdbc().sql("""
                            insert into planning.batch_work_order (batch_id, work_order_id, quantity)
                            values (:b, :w, :q)""")
                    .param("b", b.id()).param("w", wo).param("q", qty).update());
            Map<Long, String> units = stepUnit.get(b.id());
            Map<Long, Long> stepWo = new HashMap<>();
            steps.values().forEach(list -> list.forEach(s -> stepWo.put(s.id(), s.workOrderId())));
            stepQty.get(b.id()).forEach((stepId, qty) -> q.jdbc().sql("""
                            insert into planning.batch_step_plan (batch_id, step_id, work_order_id, target_quantity, unit)
                            values (:b, :s, :w, :q, :u)""")
                    .param("b", b.id()).param("s", stepId).param("w", stepWo.get(stepId))
                    .param("q", round(qty)).param("u", units.get(stepId)).update());
        }
    }

    /**
     * 一个工单的工序目标。段按"下一段"连起来，最后一段做完就是工单的产出；
     * 某一步的目标合格产出 = 工单数量 ÷ 它后面所有步骤合格率的乘积。NG 分支不算目标。
     *
     * @param from 裂变批次的起始步骤：只算从它开始（同一段 seq 不小于它，以及它后面的段）
     */
    private static void targets(List<Step> steps, BigDecimal woQty, String woUnit, Step from,
                                Map<Long, BigDecimal> targets, Map<Long, String> units) {
        Map<Long, List<Step>> bySegment = new LinkedHashMap<>();
        Map<Long, Long> next = new HashMap<>();
        for (Step s : steps) {
            if ("SEGMENT".equals(s.kind())) {
                bySegment.computeIfAbsent(s.segmentId(), k -> new ArrayList<>()).add(s);
                if (s.nextSegmentId() != null) {
                    next.put(s.segmentId(), s.nextSegmentId());
                }
            }
        }
        // 每一段后面（不含本段）所有步骤合格率的乘积
        Map<Long, BigDecimal> after = new HashMap<>();
        for (Long segment : bySegment.keySet()) {
            after.put(segment, downstreamYield(next.get(segment), bySegment, next, new HashSet<>()));
        }
        Set<Long> allowedSegments = null;
        if (from != null) {
            allowedSegments = new HashSet<>();
            for (Long s = from.segmentId(); s != null && allowedSegments.add(s); s = next.get(s)) {
                // 起始段和它后面的段
            }
        }
        for (Map.Entry<Long, List<Step>> e : bySegment.entrySet()) {
            if (allowedSegments != null && !allowedSegments.contains(e.getKey())) {
                continue;
            }
            List<Step> list = e.getValue();
            for (int i = 0; i < list.size(); i++) {
                Step s = list.get(i);
                if (from != null && s.segmentId() == from.segmentId() && s.seq() < from.seq()) {
                    continue;
                }
                BigDecimal yield = after.get(e.getKey());
                for (int j = i + 1; j < list.size(); j++) {
                    yield = yield.multiply(rate(list.get(j).yield()), MATH);
                }
                BigDecimal good = yield.signum() == 0 ? woQty : woQty.divide(yield, MATH);
                String unit = woUnit;
                if (s.finishedFactor() != null && woUnit.equals(s.finishedUnit())) {
                    good = good.divide(s.finishedFactor(), MATH);
                    unit = s.wipUnit() == null ? woUnit : s.wipUnit();
                } else if (s.semiFactor() != null && woUnit.equals(s.semiUnit())) {
                    good = good.divide(s.semiFactor(), MATH);
                    unit = s.wipUnit() == null ? woUnit : s.wipUnit();
                }
                targets.put(s.id(), good);
                units.put(s.id(), unit);
            }
        }
    }

    private static BigDecimal downstreamYield(Long segment, Map<Long, List<Step>> bySegment, Map<Long, Long> next,
                                              Set<Long> seen) {
        BigDecimal result = BigDecimal.ONE;
        for (Long s = segment; s != null && seen.add(s); s = next.get(s)) {
            for (Step step : bySegment.getOrDefault(s, List.of())) {
                result = result.multiply(rate(step.yield()), MATH);
            }
        }
        return result;
    }

    private static BigDecimal rate(BigDecimal percent) {
        return percent == null || percent.signum() <= 0 ? BigDecimal.ONE : percent.divide(HUNDRED, MATH);
    }

    static BigDecimal round(BigDecimal value) {
        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private String msg(String code, Object... args) {
        return messages.getMessage(code, args, code, LocaleContextHolder.getLocale());
    }
}
