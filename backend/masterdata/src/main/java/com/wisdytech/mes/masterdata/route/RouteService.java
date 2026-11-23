package com.wisdytech.mes.masterdata.route;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.operation.Polarity;
import com.wisdytech.mes.masterdata.route.RouteDtos.BranchInput;
import com.wisdytech.mes.masterdata.route.RouteDtos.BranchView;
import com.wisdytech.mes.masterdata.route.RouteDtos.CopyRoute;
import com.wisdytech.mes.masterdata.route.RouteDtos.CoverageGap;
import com.wisdytech.mes.masterdata.route.RouteDtos.CreateRoute;
import com.wisdytech.mes.masterdata.route.RouteDtos.FormOptions;
import com.wisdytech.mes.masterdata.route.RouteDtos.LineRef;
import com.wisdytech.mes.masterdata.route.RouteDtos.OperationChoice;
import com.wisdytech.mes.masterdata.route.RouteDtos.ProductOption;
import com.wisdytech.mes.masterdata.route.RouteDtos.RouteView;
import com.wisdytech.mes.masterdata.route.RouteDtos.StepInput;
import com.wisdytech.mes.masterdata.route.RouteDtos.StepView;
import com.wisdytech.mes.masterdata.route.RouteDtos.TimeLimitInput;
import com.wisdytech.mes.masterdata.route.RouteDtos.TimeLimitView;
import com.wisdytech.mes.masterdata.route.RouteDtos.UnitOption;
import com.wisdytech.mes.masterdata.route.RouteDtos.UpdateRoute;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 工艺流程的业务规则（2026-11-20 决策，同日改为"分段正向搭建"）：
 * <ul>
 *   <li>一个流程 = 1～多段 + 0～多条 NG 分支；同一道工序在一个流程里只出现一次；</li>
 *   <li>段 = 在同一组产线上连续做完的几道工序，做完流向"下一段"的第一步；几段流向同一段就是合并（Y 型）；
 *   没有下一段的是最后一段，产出产品；下一段不能成环；一段里不能同时有正极和负极的工序，
 *   正极段也不能流向负极段；</li>
 *   <li>NG 分支从一个有判定参数的步骤出来，每个步骤最多一条；走完回到来源那段上
 *   不晚于来源的一步（有次数上限），或者结束为待处置；</li>
 *   <li>等待时间是相对"前一步"的：同一段的上一步、流向这一段的各段的最后一步、NG 分支的来源步骤；
 *   没有前一步的步骤不能设等待时间；</li>
 *   <li>跨工序时间限制：起始工序完成 → 结束工序进站，最短或最长；结束工序要在起始工序后面（同一段后面几步，
 *   或顺着"下一段"走得到的段），不能相邻（相邻的用步骤上的等待时间），不能是 NG 分支里的步骤；</li>
 *   <li>启用前必填：名称、每段的步骤和产线、所有段汇到同一个最后一段、合并的段的产出物料、每条 NG 分支的步骤；
 *   启用时产品、工序、产出物料、产线都要是启用的；工序在这段的产线上没有工位只提示，不阻止；</li>
 *   <li>只有草稿能改，启用过的版本要改就复制为新版本；同一产品可以同时有多个启用版本。</li>
 * </ul>
 */
@Service
class RouteService {

    static final String ENTITY = "masterdata.route";
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final RouteMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    RouteService(RouteMapper mapper, AuditLog audit, JdbcClient jdbc, JsonMapper json) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
        this.json = json;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<RouteView> list() {
        List<Route> routes = mapper.selectList(Wrappers.<Route>lambdaQuery().orderByDesc(Route::getUpdatedAt));
        Map<Long, ProductOption> products = products();
        Map<Long, LineRef> lines = lines();
        Map<Long, Integer> stepCounts = new HashMap<>();
        jdbc.sql("select route_id, count(*) from masterdata.route_step group by 1")
                .query((rs, i) -> stepCounts.put(rs.getLong(1), rs.getInt(2))).list();
        Map<Long, Set<Long>> routeLines = new HashMap<>();
        jdbc.sql("""
                        select l.route_id, l.line_id from masterdata.route_line l
                        join masterdata.route_branch b on b.id = l.branch_id order by b.sort_order""")
                .query((rs, i) -> routeLines.computeIfAbsent(rs.getLong(1), k -> new LinkedHashSet<>())
                        .add(rs.getLong(2))).list();
        Map<Long, Missing> missing = missingForList();
        return routes.stream().map(r -> {
            List<LineRef> refs = routeLines.getOrDefault(r.getId(), Set.of()).stream()
                    .map(lines::get).filter(Objects::nonNull).toList();
            List<String> lacks = new ArrayList<>(missing.getOrDefault(r.getId(), Missing.NONE).fields());
            if (r.getNames() == null || r.getNames().isEmpty()) {
                lacks.addFirst("names");
            }
            return view(r, products.get(r.getProductId()), stepCounts.getOrDefault(r.getId(), 0), refs,
                    List.of(), List.of(), List.of(), lacks);
        }).toList();
    }

    @Transactional(readOnly = true)
    RouteView get(long id) {
        return fullView(load(id));
    }

    @Transactional(readOnly = true)
    FormOptions formOptions() {
        return new FormOptions(List.copyOf(products().values()), List.copyOf(operations().values()),
                List.copyOf(lines().values()), List.copyOf(units().values()));
    }

    // ---------- 保存 ----------

    @Transactional
    RouteView create(CreateRoute request) {
        Route route = new Route();
        route.setStatus(DataStatus.initial(request.activate()));
        apply(route, request.productId(), request.revision(), request.names(), request.remark(), request.ext());
        checkRevision(route);
        Model model = model(request.branches(), request.timeLimits());
        checkStructure(model);
        if (route.getStatus() != DataStatus.DRAFT) {
            completeness(route, model).requireIfNotDraft(route.getStatus());
            checkActivatable(route, model);
        }
        try {
            mapper.insert(route);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.route.revisionDuplicated", route.getRevision());
        }
        saveChildren(route.getId(), model);
        RouteView created = fullView(mapper.selectById(route.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created));
        return created;
    }

    @Transactional
    RouteView update(long id, UpdateRoute request) {
        Route route = load(id);
        if (!route.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        if (route.getStatus() != DataStatus.DRAFT) {
            throw BusinessException.conflict("masterdata.route.locked", route.getRevision());
        }
        RouteView before = fullView(route);
        apply(route, request.productId(), request.revision(), request.names(), request.remark(), request.ext());
        checkRevision(route);
        Model model = model(request.branches(), request.timeLimits());
        checkStructure(model);
        try {
            if (mapper.updateById(route) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.route.revisionDuplicated", route.getRevision());
        }
        deleteChildren(id);
        saveChildren(id, model);
        RouteView after = fullView(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, label(after), Map.of("before", before, "after", after));
        return after;
    }

    /** 复制为新版本：内容全部复制，新版本是草稿。可以复制给别的产品。 */
    @Transactional
    RouteView copy(long id, CopyRoute request) {
        Route source = load(id);
        Route route = new Route();
        route.setStatus(DataStatus.DRAFT);
        apply(route, request.productId() == null ? source.getProductId() : request.productId(), request.revision(),
                strings(source.getNames()), source.getRemark(), source.getExt());
        checkRevision(route);
        Model model = loadModel(id);
        try {
            mapper.insert(route);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.route.revisionDuplicated", route.getRevision());
        }
        saveChildren(route.getId(), model);
        RouteView created = fullView(mapper.selectById(route.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created),
                Map.of("after", created, "copiedFrom", id));
        return created;
    }

    @Transactional
    void delete(long id) {
        Route route = load(id);
        route.getStatus().checkDeletable();
        RouteView before = fullView(route);
        deleteChildren(id);
        mapper.deleteById(route);
        audit.record(ENTITY, id, AuditLog.DELETE, label(before), Map.of("before", before));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Route> targets = ids.stream().distinct().map(this::load).toList();
        Map<Long, Model> models = new HashMap<>();
        Completeness.Batch batch = Completeness.batch();
        for (Route route : targets) {
            Model model = loadModel(route.getId());
            models.put(route.getId(), model);
            batch.add(labelOf(route), completeness(route, model));
        }
        batch.orThrow();
        for (Route route : targets) {
            if (route.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            Model model = models.get(route.getId());
            // 工序的判定参数、物料类型可能在保存流程之后改过，启用时按现在的数据再检查一遍
            checkStructure(model);
            checkActivatable(route, model);
            changeStatus(route, DataStatus.ACTIVE);
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Route route = load(id);
            if (route.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            changeStatus(route, route.getStatus().deactivate());
        }
    }

    // ---------- 结构 ----------

    /** 内部模型：请求和数据库读出来的都转成它，结构检查、完整性检查都基于它。 */
    private record Model(List<Branch> branches, List<TimeLimit> timeLimits) {

        /** 只关心段和步骤时（例如列表里算缺什么） */
        Model(List<Branch> branches) {
            this(branches, List.of());
        }

        /** 流向第 i 段的段（下标）。 */
        List<Integer> incoming(int index) {
            List<Integer> result = new ArrayList<>();
            for (int i = 0; i < branches.size(); i++) {
                Branch b = branches.get(i);
                if (b.kind() == BranchKind.SEGMENT && b.next() != null && b.next() == index) {
                    result.add(i);
                }
            }
            return result;
        }
    }

    /**
     * @param next 段：流向第几段（下标），空 = 最后一段
     */
    private record Branch(BranchKind kind, Long outputMaterialId, Integer next, Long targetOperationId,
                          NgEnd endType, Long returnOperationId, List<Long> lineIds,
                          List<Step> steps) {
    }

    /** 字段含义见 {@link StepInput}。 */
    private record Step(long operationId, Integer safeTransferMinutes, Integer minProcessSeconds,
                        Integer maxProcessSeconds, BigDecimal cycleSeconds, String wipUnit, String semiUnit,
                        BigDecimal semiFactor, String finishedUnit, BigDecimal finishedFactor,
                        BigDecimal yieldPercent, Integer maxRefeeds, String remark) {

        static Step of(StepInput s) {
            return new Step(s.operationId(), s.safeTransferMinutes(), s.minProcessSeconds(), s.maxProcessSeconds(),
                    s.cycleSeconds(), blankToNull(s.wipUnit()), blankToNull(s.semiUnit()), s.semiFactor(),
                    blankToNull(s.finishedUnit()), s.finishedFactor(), s.yieldPercent(), s.maxRefeeds(),
                    blankToNull(s.remark()));
        }

        /** 用到的计量单位 */
        List<String> units() {
            return Stream.of(wipUnit, semiUnit, finishedUnit).filter(Objects::nonNull).toList();
        }
    }

    private record TimeLimit(long fromOperationId, long toOperationId, Integer minMinutes, Integer maxMinutes,
                             String remark) {
    }

    /** 请求转成内部模型：只对段或 NG 分支有意义的字段清掉，NG 分支默认待处置。 */
    private static Model model(List<BranchInput> inputs, List<TimeLimitInput> limitInputs) {
        List<Branch> branches = new ArrayList<>();
        for (BranchInput b : inputs) {
            List<Step> steps = b.steps().stream().map(Step::of).toList();
            List<Long> lineIds = b.kind() == BranchKind.NG || b.lineIds() == null ? List.of()
                    : List.copyOf(new LinkedHashSet<>(b.lineIds()));
            branches.add(switch (b.kind()) {
                case SEGMENT -> new Branch(BranchKind.SEGMENT, b.outputMaterialId(), b.next(), null, null, null,
                        lineIds, steps);
                case NG -> {
                    NgEnd end = b.endType() == null ? NgEnd.HOLD : b.endType();
                    boolean back = end == NgEnd.RETURN;
                    yield new Branch(BranchKind.NG, null, null, b.targetOperationId(), end,
                            back ? b.returnOperationId() : null, List.of(), steps);
                }
            });
        }
        List<TimeLimit> limits = limitInputs == null ? List.of() : limitInputs.stream()
                .map(l -> new TimeLimit(l.fromOperationId(), l.toOperationId(), l.minMinutes(), l.maxMinutes(),
                        blankToNull(l.remark())))
                .toList();
        return new Model(branches, limits);
    }

    /** 一步在哪段（或 NG 分支）的第几步（从 0 开始）。 */
    private record Position(Branch branch, int index) {
    }

    private static Map<Long, Position> positions(Model model) {
        Map<Long, Position> result = new HashMap<>();
        for (Branch b : model.branches()) {
            for (int i = 0; i < b.steps().size(); i++) {
                result.put(b.steps().get(i).operationId(), new Position(b, i));
            }
        }
        return result;
    }

    /**
     * 结构检查（草稿也要对）：至少一段、工序存在且不重复、下一段存在且不成环、一段里极性一致、
     * NG 来源有判定参数且每步最多一条、返回点不晚于来源、步骤的加工时长和单位对、产出物料和产线存在。
     */
    private void checkStructure(Model model) {
        List<Branch> all = model.branches();
        if (all.stream().noneMatch(b -> b.kind() == BranchKind.SEGMENT)) {
            throw new BusinessException("masterdata.route.segmentRequired");
        }
        Map<Long, OperationChoice> operations = operations();
        Map<Long, LineRef> lines = lines();
        Map<String, UnitOption> units = null;
        Set<Long> seen = new HashSet<>();
        for (Branch b : all) {
            for (Step s : b.steps()) {
                OperationChoice op = operations.get(s.operationId());
                if (op == null) {
                    throw new BusinessException("masterdata.route.operationNotFound", String.valueOf(s.operationId()));
                }
                if (!seen.add(s.operationId())) {
                    throw new BusinessException("masterdata.route.operationDuplicated", op.code());
                }
                checkStep(s, op.code());
                for (String unit : s.units()) {
                    units = units == null ? units() : units;
                    if (!units.containsKey(unit)) {
                        throw new BusinessException("masterdata.route.unitNotFound", op.code(), unit);
                    }
                }
            }
            for (Long lineId : b.lineIds()) {
                if (!lines.containsKey(lineId)) {
                    throw new BusinessException("masterdata.route.lineNotFound", String.valueOf(lineId));
                }
            }
        }
        Map<Long, Position> positions = positions(model);
        Map<Long, ProductOption> products = null;
        Set<Long> ngSources = new HashSet<>();
        for (int i = 0; i < all.size(); i++) {
            Branch b = all.get(i);
            if (b.kind() == BranchKind.SEGMENT) {
                checkNext(all, i);
                // 一段里不能同时有正极和负极的工序；正极段不能流向负极段（反过来也一样）
                Polarity polarity = polarity(b, operations);
                Polarity next = b.next() == null ? Polarity.NONE : polarity(all.get(b.next()), operations);
                if (polarity != Polarity.NONE && next != Polarity.NONE && next != polarity) {
                    throw new BusinessException("masterdata.route.nextPolarityMismatch", i + 1, b.next() + 1);
                }
                if (b.outputMaterialId() != null) {
                    products = products == null ? products() : products;
                    if (!products.containsKey(b.outputMaterialId())) {
                        throw new BusinessException("masterdata.route.outputNotProduct",
                                String.valueOf(b.outputMaterialId()));
                    }
                }
            }
            if (b.kind() == BranchKind.NG) {
                if (b.targetOperationId() == null) {
                    throw new BusinessException("masterdata.route.ngSourceRequired");
                }
                Position source = positions.get(b.targetOperationId());
                String sourceCode = code(operations, b.targetOperationId());
                if (source == null || source.branch().kind() == BranchKind.NG) {
                    throw new BusinessException("masterdata.route.ngSourceInvalid", sourceCode);
                }
                if (!operations.get(b.targetOperationId()).judgeable()) {
                    throw new BusinessException("masterdata.route.ngSourceNotJudgeable", sourceCode);
                }
                if (!ngSources.add(b.targetOperationId())) {
                    throw new BusinessException("masterdata.route.ngSourceDuplicated", sourceCode);
                }
                if (b.endType() == NgEnd.RETURN) {
                    Position back = b.returnOperationId() == null ? null : positions.get(b.returnOperationId());
                    if (back == null || back.branch() != source.branch() || back.index() > source.index()) {
                        throw new BusinessException("masterdata.route.ngReturnInvalid", sourceCode);
                    }
                }
            }
        }
        checkTimeLimits(model, positions, operations);
    }

    /** 一步自己的字段：最短加工时长不大于最长；半成品、成品的单位和折算系数一起填，并且先有在制品主单位。 */
    private static void checkStep(Step s, String code) {
        if (s.minProcessSeconds() != null && s.maxProcessSeconds() != null
                && s.minProcessSeconds() > s.maxProcessSeconds()) {
            throw new BusinessException("masterdata.route.processRange", code);
        }
        if ((s.semiUnit() == null) != (s.semiFactor() == null)
                || (s.finishedUnit() == null) != (s.finishedFactor() == null)) {
            throw new BusinessException("masterdata.route.factorPair", code);
        }
        if (s.wipUnit() == null && (s.semiUnit() != null || s.finishedUnit() != null)) {
            throw new BusinessException("masterdata.route.wipUnitFirst", code);
        }
    }

    /** 跨工序时间限制：两步都在段里、结束在起始后面、相邻时只能有最短、至少有最短或最长、最短不大于最长、不重复。 */
    private static void checkTimeLimits(Model model, Map<Long, Position> positions,
                                        Map<Long, OperationChoice> operations) {
        Set<List<Long>> seen = new HashSet<>();
        for (TimeLimit l : model.timeLimits()) {
            String from = code(operations, l.fromOperationId());
            String to = code(operations, l.toOperationId());
            for (Long id : List.of(l.fromOperationId(), l.toOperationId())) {
                Position p = positions.get(id);
                if (p == null || p.branch().kind() != BranchKind.SEGMENT) {
                    throw new BusinessException("masterdata.route.limitStepInvalid", code(operations, id));
                }
            }
            if (l.minMinutes() == null && l.maxMinutes() == null) {
                throw new BusinessException("masterdata.route.limitValue", from, to);
            }
            if (l.minMinutes() != null && l.maxMinutes() != null && l.minMinutes() > l.maxMinutes()) {
                throw new BusinessException("masterdata.route.limitRange", from, to);
            }
            Position start = positions.get(l.fromOperationId());
            Position end = positions.get(l.toOperationId());
            int distance = distance(model, start, end);
            if (distance <= 0) {
                throw new BusinessException("masterdata.route.limitOrder", from, to);
            }
            if (distance == 1 && l.maxMinutes() != null) {
                // 相邻两步的最长时间就是起始工序的安全流转时间，不在两个地方写同一个要求；只有最短（静置）可以
                throw new BusinessException("masterdata.route.limitAdjacent", from, to);
            }
            if (!seen.add(List.of(l.fromOperationId(), l.toOperationId()))) {
                throw new BusinessException("masterdata.route.limitDuplicated", from, to);
            }
        }
    }

    /**
     * 从 start 往后走几步到 end（同一段里数下标，跨段时顺着"下一段"走）；走不到返回 -1。
     * 1 表示相邻：同一段里的下一步，或者 start 是段的最后一步、end 是它下一段的第一步。
     */
    private static int distance(Model model, Position start, Position end) {
        List<Branch> all = model.branches();
        int steps = start.branch().steps().size() - start.index();
        if (start.branch() == end.branch()) {
            return end.index() > start.index() ? end.index() - start.index() : -1;
        }
        Set<Integer> visited = new HashSet<>();
        Integer next = start.branch().next();
        while (next != null && visited.add(next)) {
            Branch b = all.get(next);
            if (b == end.branch()) {
                return steps + end.index();
            }
            steps += b.steps().size();
            next = b.next();
        }
        return -1;
    }

    /** 一段的极性：第一个正极或负极工序的极性；同时有正极和负极的工序时报错。 */
    private static Polarity polarity(Branch b, Map<Long, OperationChoice> operations) {
        Polarity polarity = Polarity.NONE;
        for (Step s : b.steps()) {
            OperationChoice op = operations.get(s.operationId());
            if (op.polarity() == Polarity.NONE) {
                continue;
            }
            if (polarity != Polarity.NONE && op.polarity() != polarity) {
                throw new BusinessException("masterdata.route.polarityMismatch", op.code());
            }
            polarity = op.polarity();
        }
        return polarity;
    }

    /** 下一段要是另一段，顺着"下一段"走不能回到自己。 */
    private static void checkNext(List<Branch> all, int index) {
        Integer next = all.get(index).next();
        Set<Integer> visited = new HashSet<>(List.of(index));
        while (next != null) {
            if (next < 0 || next >= all.size() || all.get(next).kind() != BranchKind.SEGMENT || !visited.add(next)) {
                throw new BusinessException("masterdata.route.nextInvalid", index + 1);
            }
            next = all.get(next).next();
        }
    }

    /** 启用前必填：名称；每段的步骤和产线；每一步的在制品主单位；所有段汇到同一个最后一段；合并的段的产出物料；每条 NG 分支的步骤。 */
    private static Completeness completeness(Route route, Model model) {
        Missing m = missing(model);
        Completeness check = Completeness.check().require("names", "masterdata.route.field.names", route.getNames());
        for (String field : m.fields()) {
            check.require(field, "masterdata.route.field." + field, null);
        }
        return check;
    }

    /** 结构上没填的内容（除名称以外），字段名对应 masterdata.route.field.* 翻译键。 */
    private record Missing(List<String> fields) {
        static final Missing NONE = new Missing(List.of());
    }

    private static Missing missing(Model model) {
        Set<String> fields = new LinkedHashSet<>();
        List<Branch> all = model.branches();
        int finals = 0;
        for (int i = 0; i < all.size(); i++) {
            Branch b = all.get(i);
            if (b.kind() == BranchKind.SEGMENT) {
                if (b.steps().isEmpty()) {
                    fields.add("segmentSteps");
                }
                if (b.lineIds().isEmpty()) {
                    fields.add("segmentLines");
                }
                if (b.steps().stream().anyMatch(s -> s.wipUnit() == null)) {
                    fields.add("wipUnit");
                }
                if (b.next() == null) {
                    finals++;
                } else if (b.outputMaterialId() == null && model.incoming(b.next()).size() > 1) {
                    fields.add("mergeOutput");
                }
            }
            if (b.kind() == BranchKind.NG && b.steps().isEmpty()) {
                fields.add("ngSteps");
            }
            if (b.kind() == BranchKind.NG && b.steps().stream().anyMatch(s -> s.wipUnit() == null)) {
                fields.add("wipUnit");
            }
        }
        if (finals != 1) {
            fields.add("joined");
        }
        return new Missing(List.copyOf(fields));
    }

    /** 启用时：产品、工序、产出物料、产线、步骤用到的计量单位都要是启用的。 */
    private void checkActivatable(Route route, Model model) {
        Map<Long, ProductOption> products = products();
        ProductOption product = products.get(route.getProductId());
        if (product == null || product.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.route.productNotActive",
                    product == null ? route.getProductId() : product.code());
        }
        Map<Long, OperationChoice> operations = operations();
        Map<Long, LineRef> lines = lines();
        Map<String, UnitOption> units = units();
        for (Branch b : model.branches()) {
            for (Step s : b.steps()) {
                OperationChoice op = operations.get(s.operationId());
                if (op.status() != DataStatus.ACTIVE) {
                    throw new BusinessException("masterdata.route.operationNotActive", op.code());
                }
                for (String unit : s.units()) {
                    if (units.get(unit).status() != DataStatus.ACTIVE) {
                        throw new BusinessException("masterdata.route.unitNotActive", op.code(), unit);
                    }
                }
            }
            if (b.outputMaterialId() != null && products.get(b.outputMaterialId()).status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.route.outputNotActive",
                        products.get(b.outputMaterialId()).code());
            }
            for (Long lineId : b.lineIds()) {
                if (lines.get(lineId).status() != DataStatus.ACTIVE) {
                    throw new BusinessException("masterdata.route.lineNotActive", lines.get(lineId).code());
                }
            }
        }
    }

    private void checkRevision(Route route) {
        ProductOption product = products().get(route.getProductId());
        if (product == null) {
            throw new BusinessException("masterdata.route.productNotFound", String.valueOf(route.getProductId()));
        }
        boolean duplicated = mapper.exists(Wrappers.<Route>lambdaQuery()
                .eq(Route::getProductId, route.getProductId()).eq(Route::getRevision, route.getRevision())
                .ne(route.getId() != null, Route::getId, route.getId()));
        if (duplicated) {
            throw BusinessException.conflict("masterdata.route.revisionDuplicated", route.getRevision());
        }
    }

    // ---------- 子表读写 ----------

    private void deleteChildren(long routeId) {
        jdbc.sql("delete from masterdata.route_time_limit where route_id = :id").param("id", routeId).update();
        jdbc.sql("delete from masterdata.route_line where route_id = :id").param("id", routeId).update();
        jdbc.sql("delete from masterdata.route_step where route_id = :id").param("id", routeId).update();
        jdbc.sql("delete from masterdata.route_branch where route_id = :id").param("id", routeId).update();
    }

    private void saveChildren(long routeId, Model model) {
        List<Long> ids = new ArrayList<>();
        int order = 0;
        for (Branch b : model.branches()) {
            order += 10;
            long branchId = jdbc.sql("""
                            insert into masterdata.route_branch (route_id, kind, sort_order, output_material_id,
                                target_operation_id, end_type, return_operation_id)
                            values (:route, :kind, :sort, :output, :target, :end, :back)
                            returning id""")
                    .param("route", routeId).param("kind", b.kind().name()).param("sort", order)
                    .param("output", b.outputMaterialId()).param("target", b.targetOperationId())
                    .param("end", b.endType() == null ? null : b.endType().name())
                    .param("back", b.returnOperationId())
                    .query(Long.class).single();
            ids.add(branchId);
            int seq = 0;
            for (Step s : b.steps()) {
                jdbc.sql("""
                                insert into masterdata.route_step (route_id, branch_id, operation_id, seq,
                                    safe_transfer_minutes, min_process_seconds, max_process_seconds, cycle_seconds,
                                    wip_unit, semi_unit, semi_factor, finished_unit, finished_factor,
                                    yield_percent, max_refeeds, remark)
                                values (:route, :branch, :op, :seq, :transfer, :minProcess, :maxProcess, :cycle,
                                    :wip, :semi, :semiFactor, :finished, :finishedFactor, :yield, :refeeds, :remark)""")
                        .param("route", routeId).param("branch", branchId).param("op", s.operationId())
                        .param("seq", ++seq).param("transfer", s.safeTransferMinutes())
                        .param("minProcess", s.minProcessSeconds()).param("maxProcess", s.maxProcessSeconds())
                        .param("cycle", s.cycleSeconds()).param("wip", s.wipUnit()).param("semi", s.semiUnit())
                        .param("semiFactor", s.semiFactor()).param("finished", s.finishedUnit())
                        .param("finishedFactor", s.finishedFactor()).param("yield", s.yieldPercent())
                        .param("refeeds", s.maxRefeeds()).param("remark", s.remark())
                        .update();
            }
            for (Long lineId : b.lineIds()) {
                jdbc.sql("insert into masterdata.route_line (branch_id, line_id, route_id) values (:b, :l, :r)")
                        .param("b", branchId).param("l", lineId).param("r", routeId).update();
            }
        }
        int limitOrder = 0;
        for (TimeLimit l : model.timeLimits()) {
            jdbc.sql("""
                            insert into masterdata.route_time_limit (route_id, sort_order, from_operation_id,
                                to_operation_id, min_minutes, max_minutes, remark)
                            values (:route, :sort, :from, :to, :min, :max, :remark)""")
                    .param("route", routeId).param("sort", limitOrder += 10).param("from", l.fromOperationId())
                    .param("to", l.toOperationId()).param("min", l.minMinutes()).param("max", l.maxMinutes())
                    .param("remark", l.remark()).update();
        }
        // 下一段在全部插入以后才有 ID
        for (int i = 0; i < model.branches().size(); i++) {
            Integer next = model.branches().get(i).next();
            if (next != null) {
                jdbc.sql("update masterdata.route_branch set next_branch_id = :next where id = :id")
                        .param("next", ids.get(next)).param("id", ids.get(i)).update();
            }
        }
    }

    private record StoredBranch(long id, Branch branch) {
    }

    private List<StoredBranch> loadBranches(long routeId) {
        Map<Long, List<Step>> steps = new HashMap<>();
        jdbc.sql("""
                        select branch_id, operation_id, safe_transfer_minutes, min_process_seconds,
                               max_process_seconds, cycle_seconds, wip_unit, semi_unit, semi_factor, finished_unit,
                               finished_factor, yield_percent, max_refeeds, remark
                        from masterdata.route_step where route_id = :id order by branch_id, seq""")
                .param("id", routeId)
                .query((rs, i) -> steps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Step(
                        rs.getLong(2), (Integer) rs.getObject(3), (Integer) rs.getObject(4),
                        (Integer) rs.getObject(5), plain(rs.getBigDecimal(6)), rs.getString(7), rs.getString(8),
                        plain(rs.getBigDecimal(9)), rs.getString(10), plain(rs.getBigDecimal(11)),
                        plain(rs.getBigDecimal(12)), (Integer) rs.getObject(13), rs.getString(14))))
                .list();
        Map<Long, List<Long>> lineIds = new HashMap<>();
        jdbc.sql("select branch_id, line_id from masterdata.route_line where route_id = :id order by line_id")
                .param("id", routeId)
                .query((rs, i) -> lineIds.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        List<Long> order = new ArrayList<>();
        Map<Long, Long> nextIds = new HashMap<>();
        List<StoredBranch> raw = jdbc.sql("""
                        select id, kind, output_material_id, next_branch_id, target_operation_id, end_type,
                               return_operation_id
                        from masterdata.route_branch where route_id = :id order by sort_order""")
                .param("id", routeId)
                .query((rs, i) -> {
                    long id = rs.getLong(1);
                    order.add(id);
                    Long nextId = (Long) rs.getObject(4);
                    if (nextId != null) {
                        nextIds.put(id, nextId);
                    }
                    String end = rs.getString(6);
                    return new StoredBranch(id, new Branch(BranchKind.valueOf(rs.getString(2)),
                            (Long) rs.getObject(3), null, (Long) rs.getObject(5),
                            end == null ? null : NgEnd.valueOf(end), (Long) rs.getObject(7),
                            lineIds.getOrDefault(id, List.of()),
                            steps.getOrDefault(id, List.of())));
                })
                .list();
        // 下一段的 ID 换成下标
        return raw.stream().map(sb -> {
            Long nextId = nextIds.get(sb.id());
            if (nextId == null) {
                return sb;
            }
            Branch b = sb.branch();
            return new StoredBranch(sb.id(), new Branch(b.kind(), b.outputMaterialId(), order.indexOf(nextId),
                    b.targetOperationId(), b.endType(), b.returnOperationId(), b.lineIds(), b.steps()));
        }).toList();
    }

    private Model loadModel(long routeId) {
        return new Model(loadBranches(routeId).stream().map(StoredBranch::branch).toList(), loadTimeLimits(routeId));
    }

    private List<TimeLimit> loadTimeLimits(long routeId) {
        return jdbc.sql("""
                        select from_operation_id, to_operation_id, min_minutes, max_minutes, remark
                        from masterdata.route_time_limit where route_id = :id order by sort_order""")
                .param("id", routeId)
                .query((rs, i) -> new TimeLimit(rs.getLong(1), rs.getLong(2), (Integer) rs.getObject(3),
                        (Integer) rs.getObject(4), rs.getString(5)))
                .list();
    }

    /** 列表用：每个流程结构上缺什么（一次查出全部流程的线和步骤数）。 */
    private Map<Long, Missing> missingForList() {
        Map<Long, List<Branch>> byRoute = new HashMap<>();
        jdbc.sql("""
                        select b.route_id, b.kind, b.output_material_id,
                               case when n.id is null then null else (select count(*) from masterdata.route_branch p
                                where p.route_id = b.route_id and p.sort_order < n.sort_order) end,
                               (select count(*) from masterdata.route_step s where s.branch_id = b.id),
                               (select count(*) from masterdata.route_line l where l.branch_id = b.id),
                               (select count(*) from masterdata.route_step s where s.branch_id = b.id
                                and s.wip_unit is null)
                        from masterdata.route_branch b left join masterdata.route_branch n on n.id = b.next_branch_id
                        order by b.route_id, b.sort_order""")
                .query((rs, i) -> {
                    int steps = rs.getInt(5);
                    int lines = rs.getInt(6);
                    Number next = (Number) rs.getObject(4);
                    List<Step> fakeSteps = new ArrayList<>();
                    int withoutUnit = rs.getInt(7);
                    for (int k = 0; k < steps; k++) {
                        // 只关心有没有在制品主单位
                        fakeSteps.add(new Step(k, null, null, null, null, k < withoutUnit ? null : "-", null, null,
                                null, null, null, null, null));
                    }
                    List<Long> fakeLines = new ArrayList<>();
                    for (long k = 0; k < lines; k++) {
                        fakeLines.add(k);
                    }
                    return byRoute.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Branch(
                            BranchKind.valueOf(rs.getString(2)), (Long) rs.getObject(3),
                            next == null ? null : next.intValue(), null, null, null, fakeLines, fakeSteps));
                })
                .list();
        Map<Long, Missing> result = new HashMap<>();
        byRoute.forEach((id, branches) -> result.put(id, missing(new Model(branches))));
        return result;
    }

    // ---------- 引用的数据 ----------

    /** 产品（物料类型 PRODUCT），未删除的都返回。 */
    private Map<Long, ProductOption> products() {
        Map<Long, ProductOption> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, code, name, spec, status from masterdata.material
                        where material_type = 'PRODUCT' and not deleted order by code""")
                .query((rs, i) -> new ProductOption(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        DataStatus.valueOf(rs.getString(5))))
                .list().forEach(p -> result.put(p.id(), p));
        return result;
    }

    /** 工序（未删除的），带"能不能拉出 NG 分支"和"哪些产线上有工位"。 */
    private Map<Long, OperationChoice> operations() {
        Map<Long, List<Long>> linesOf = new HashMap<>();
        coverage().forEach((lineId, ops) -> ops.forEach(op -> linesOf.computeIfAbsent(op, k -> new ArrayList<>())
                .add(lineId)));
        Map<Long, OperationChoice> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select o.id, o.code, o.names::text, o.polarity, a.name, o.status,
                               exists (select 1 from masterdata.operation_param p where p.operation_id = o.id
                                       and p.param_type = 'PRODUCT' and p.judge)
                        from masterdata.operation o left join masterdata.plant_unit a on a.id = o.area_id
                        where not o.deleted order by o.sort_order, o.code""")
                .query((rs, i) -> new OperationChoice(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        Polarity.valueOf(rs.getString(4)), rs.getString(5), DataStatus.valueOf(rs.getString(6)),
                        rs.getBoolean(7), linesOf.getOrDefault(rs.getLong(1), List.of()).stream().sorted().toList()))
                .list().forEach(o -> result.put(o.id(), o));
        return result;
    }

    /** 计量单位（未删除的）：编码 → 单位。 */
    private Map<String, UnitOption> units() {
        Map<String, UnitOption> result = new LinkedHashMap<>();
        jdbc.sql("select code, names::text, status from masterdata.uom where not deleted order by code")
                .query((rs, i) -> new UnitOption(rs.getString(1), names(rs.getString(2)),
                        DataStatus.valueOf(rs.getString(3))))
                .list().forEach(u -> result.put(u.code(), u));
        return result;
    }

    /** 数据库的 numeric 带着补齐的小数位（1200.000000），返回前去掉 */
    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : new BigDecimal(value.stripTrailingZeros().toPlainString());
    }

    /** 产线（未删除的）。 */
    private Map<Long, LineRef> lines() {
        Map<Long, LineRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, code, name, status from masterdata.plant_unit
                        where kind = 'LINE' and not deleted order by sort_order, code""")
                .query((rs, i) -> new LineRef(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(l -> result.put(l.id(), l));
        return result;
    }

    /** 每条产线上有启用工位的工序：line_id → operation_id 集合。 */
    private Map<Long, Set<Long>> coverage() {
        Map<Long, Set<Long>> result = new HashMap<>();
        jdbc.sql("""
                        select parent_id, operation_id from masterdata.plant_unit
                        where kind = 'STATION' and status = 'ACTIVE' and not deleted and operation_id is not null""")
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getLong(2)))
                .list();
        return result;
    }

    // ---------- 内部 ----------

    private void changeStatus(Route route, DataStatus next) {
        DataStatus before = route.getStatus();
        route.setStatus(next);
        if (mapper.updateById(route) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, route.getId(), AuditLog.UPDATE, labelOf(route),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private Route load(long id) {
        Route route = mapper.selectById(id);
        if (route == null) {
            throw BusinessException.notFound("masterdata.route.notFound", String.valueOf(id));
        }
        return route;
    }

    private static void apply(Route route, Long productId, String revision, Map<String, String> names, String remark,
                              Map<String, Object> ext) {
        route.setProductId(productId);
        route.setRevision(revision.strip());
        Map<String, Object> clean = new LinkedHashMap<>();
        names.forEach((tag, name) -> {
            if (StringUtils.hasText(name)) {
                clean.put(tag, name.strip());
            }
        });
        route.setNames(clean);
        route.setRemark(blankToNull(remark));
        route.setExt(ext == null ? Map.of() : ext);
    }

    private RouteView fullView(Route route) {
        Map<Long, ProductOption> products = products();
        Map<Long, OperationChoice> operations = operations();
        Map<Long, LineRef> lines = lines();
        List<StoredBranch> stored = loadBranches(route.getId());
        Model model = new Model(stored.stream().map(StoredBranch::branch).toList(), loadTimeLimits(route.getId()));
        Map<Long, Position> positions = positions(model);
        Map<Long, Set<Long>> coverage = coverage();

        List<BranchView> branches = new ArrayList<>();
        List<CoverageGap> gaps = new ArrayList<>();
        Set<Long> allLines = new LinkedHashSet<>();
        int stepCount = 0;
        for (StoredBranch sb : stored) {
            Branch b = sb.branch();
            List<StepView> steps = new ArrayList<>();
            for (int i = 0; i < b.steps().size(); i++) {
                Step s = b.steps().get(i);
                OperationChoice op = operations.get(s.operationId());
                steps.add(new StepView(s.operationId(), op == null ? null : op.code(),
                        op == null ? Map.of() : op.names(), op == null ? null : op.polarity(),
                        op == null ? null : op.status(), op != null && op.judgeable(), i + 1,
                        s.safeTransferMinutes(), s.minProcessSeconds(), s.maxProcessSeconds(), s.cycleSeconds(),
                        s.wipUnit(), s.semiUnit(), s.semiFactor(), s.finishedUnit(), s.finishedFactor(),
                        s.yieldPercent(), s.maxRefeeds(), s.remark()));
            }
            stepCount += steps.size();
            allLines.addAll(b.lineIds());
            // NG 分支跟着来源那段的产线
            List<Long> effectiveLines = b.lineIds();
            if (b.kind() == BranchKind.NG && b.targetOperationId() != null
                    && positions.containsKey(b.targetOperationId())) {
                effectiveLines = positions.get(b.targetOperationId()).branch().lineIds();
            }
            for (Step s : b.steps()) {
                for (Long lineId : effectiveLines) {
                    if (!coverage.getOrDefault(lineId, Set.of()).contains(s.operationId()) && lines.containsKey(lineId)) {
                        gaps.add(new CoverageGap(s.operationId(), code(operations, s.operationId()), lineId,
                                lines.get(lineId).code()));
                    }
                }
            }
            ProductOption output = b.outputMaterialId() == null ? null : products.get(b.outputMaterialId());
            branches.add(new BranchView(sb.id(), b.kind(), branches.size(), b.outputMaterialId(),
                    output == null ? null : output.code(), output == null ? null : output.name(), b.next(),
                    b.targetOperationId(), b.endType(), b.returnOperationId(),
                    b.lineIds().stream().map(lines::get).filter(Objects::nonNull).toList(), steps));
        }
        List<LineRef> lineRefs = allLines.stream().map(lines::get).filter(Objects::nonNull).toList();
        List<TimeLimitView> limits = model.timeLimits().stream()
                .map(l -> new TimeLimitView(l.fromOperationId(), code(operations, l.fromOperationId()),
                        l.toOperationId(), code(operations, l.toOperationId()), l.minMinutes(), l.maxMinutes(),
                        l.remark()))
                .toList();
        return view(route, products.get(route.getProductId()), stepCount, lineRefs, branches, limits, gaps,
                completeness(route, model).missingFields());
    }

    private static RouteView view(Route r, ProductOption product, int stepCount, List<LineRef> lines,
                                  List<BranchView> branches, List<TimeLimitView> timeLimits,
                                  List<CoverageGap> gaps, List<String> missing) {
        return new RouteView(r.getId(), r.getProductId(), product == null ? null : product.code(),
                product == null ? null : product.name(), r.getRevision(), strings(r.getNames()), r.getStatus(),
                missing, stepCount, lines, branches, timeLimits, gaps, r.getRemark(), r.getExt(), r.getVersion(),
                r.getUpdatedBy(), r.getUpdatedAt());
    }

    private static String label(RouteView v) {
        return v.productCode() + "/" + v.revision();
    }

    private String labelOf(Route route) {
        ProductOption product = products().get(route.getProductId());
        return (product == null ? String.valueOf(route.getProductId()) : product.code()) + "/" + route.getRevision();
    }

    private static String code(Map<Long, OperationChoice> operations, Long id) {
        OperationChoice op = id == null ? null : operations.get(id);
        return op == null ? String.valueOf(id) : op.code();
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }

    private static String blankToNull(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }

    private static Map<String, String> strings(Map<String, Object> names) {
        Map<String, String> result = new LinkedHashMap<>();
        if (names != null) {
            names.forEach((k, v) -> result.put(k, Objects.toString(v, "")));
        }
        return result;
    }
}
