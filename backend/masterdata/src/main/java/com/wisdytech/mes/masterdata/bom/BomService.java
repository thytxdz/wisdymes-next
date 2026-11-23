package com.wisdytech.mes.masterdata.bom;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.bom.BomDtos.AlternateInput;
import com.wisdytech.mes.masterdata.bom.BomDtos.AlternateView;
import com.wisdytech.mes.masterdata.bom.BomDtos.BomView;
import com.wisdytech.mes.masterdata.bom.BomDtos.Change;
import com.wisdytech.mes.masterdata.bom.BomDtos.ChangeView;
import com.wisdytech.mes.masterdata.bom.BomDtos.CopyBom;
import com.wisdytech.mes.masterdata.bom.BomDtos.CreateBom;
import com.wisdytech.mes.masterdata.bom.BomDtos.FormOptions;
import com.wisdytech.mes.masterdata.bom.BomDtos.ItemInput;
import com.wisdytech.mes.masterdata.bom.BomDtos.ItemView;
import com.wisdytech.mes.masterdata.bom.BomDtos.MaterialOption;
import com.wisdytech.mes.masterdata.bom.BomDtos.OperationOption;
import com.wisdytech.mes.masterdata.bom.BomDtos.TreeNode;
import com.wisdytech.mes.masterdata.bom.BomDtos.UnitOption;
import com.wisdytech.mes.masterdata.bom.BomDtos.UpdateBom;
import com.wisdytech.mes.masterdata.route.ProductOperations;
import com.wisdytech.mes.masterdata.route.ProductOperations.OperationGroup;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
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
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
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
 * BOM 的业务规则（2026-11-21 决策）：
 * <ul>
 *   <li>一张 BOM = 一个产品（物料类型 PRODUCT）+ 用途（标准 / 返工）+ 版本；子项是产品或物料（不能是工装备件）；</li>
 *   <li>多层：产品类子项按它自己"当前使用"的 BOM 展开（只用来查看；下计划时拆成独立的下层工单），不能成环；
 *   标准 BOM 的子项和替代料不能是父项自己，返工 BOM 可以（投入要返工的产品本身）；</li>
 *   <li>用量按"每基本数量个父项"；标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)；
 *   固定损耗每张工单一次，不算进标准用量；</li>
 *   <li>每行选工序（启用前必填）；同一工序 + 物料不能出现两次（同一物料分到两道工序写两行）；</li>
 *   <li>单位要能换算成物料的基本单位（同类别的单位，或物料自己维护了换算的单位）；</li>
 *   <li>替代料：不能和主料、同一行的其他替代料重复，顺序就是优先级；</li>
 *   <li>启用前必填：基本单位、生效日期、至少一行、每行的工序 / 理论用量 / 单位、替代料的理论用量 / 单位；
 *   启用时产品、物料、工序、单位都要是启用的；</li>
 *   <li>草稿、启用、停用的版本都能改，改动记变更记录；只有草稿能删除；
 *   同一产品 + 用途里，已启用、生效日期不晚于今天的版本中最新的那个是"当前使用"的版本。</li>
 * </ul>
 */
@Service
class BomService {

    static final String ENTITY = "masterdata.bom";
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };
    private static final MathContext MATH = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** 多层展开最多几层（防止数据异常时无限展开） */
    private static final int MAX_DEPTH = 10;

    private final BomMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ProductOperations productOperations;

    BomService(BomMapper mapper, AuditLog audit, JdbcClient jdbc, JsonMapper json,
               ProductOperations productOperations) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
        this.json = json;
        this.productOperations = productOperations;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<BomView> list() {
        List<Bom> boms = mapper.selectList(Wrappers.<Bom>lambdaQuery().orderByDesc(Bom::getUpdatedAt));
        Map<Long, MaterialRef> materials = materials();
        Set<Long> current = currentIds(boms);
        Map<Long, ListStats> stats = new HashMap<>();
        jdbc.sql("""
                        select i.bom_id, count(*),
                               count(*) filter (where i.operation_id is null),
                               count(*) filter (where i.quantity is null),
                               count(*) filter (where i.unit is null),
                               (select count(*) from masterdata.bom_alternate a where a.bom_id = i.bom_id
                                and a.quantity is null),
                               (select count(*) from masterdata.bom_alternate a where a.bom_id = i.bom_id
                                and a.unit is null)
                        from masterdata.bom_item i group by i.bom_id""")
                .query((rs, i) -> stats.put(rs.getLong(1), new ListStats(rs.getInt(2), rs.getInt(3) > 0,
                        rs.getInt(4) > 0, rs.getInt(5) > 0, rs.getInt(6) > 0, rs.getInt(7) > 0)))
                .list();
        return boms.stream().map(b -> {
            ListStats s = stats.getOrDefault(b.getId(), ListStats.EMPTY);
            List<String> missing = missing(b, s.count() > 0, s.noOperation(), s.noQuantity(), s.noUnit(),
                    s.altNoQuantity(), s.altNoUnit());
            return view(b, materials.get(b.getMaterialId()), current.contains(b.getId()), missing, s.count(),
                    List.of());
        }).toList();
    }

    private record ListStats(int count, boolean noOperation, boolean noQuantity, boolean noUnit,
                             boolean altNoQuantity, boolean altNoUnit) {
        static final ListStats EMPTY = new ListStats(0, false, false, false, false, false);
    }

    @Transactional(readOnly = true)
    BomView get(long id) {
        return fullView(load(id));
    }

    @Transactional(readOnly = true)
    FormOptions formOptions() {
        List<MaterialOption> materials = materials().values().stream()
                .map(m -> new MaterialOption(m.id(), m.code(), m.name(), m.spec(), m.type(), m.status(), m.unit(),
                        m.bomUnit(), List.copyOf(m.extraUnits().keySet())))
                .toList();
        List<UnitOption> units = units().values().stream()
                .map(u -> new UnitOption(u.code(), u.names(), u.category(), u.status())).toList();
        return new FormOptions(materials, List.copyOf(operations().values()), units);
    }

    @Transactional(readOnly = true)
    List<OperationGroup> operationGroups(long materialId) {
        return productOperations.groups(materialId);
    }

    /** 多层展开：每个节点是"做 1 个顶层产品（顶层 BOM 的基本单位）需要多少"，损耗一层层算进去。 */
    @Transactional(readOnly = true)
    List<TreeNode> tree(long id) {
        Bom top = load(id);
        Map<Long, MaterialRef> materials = materials();
        Map<String, UnitInfo> units = units();
        Map<Long, OperationOption> operations = operations();
        Map<Long, Bom> currentByMaterial = new HashMap<>();
        List<Bom> standard = mapper.selectList(Wrappers.<Bom>lambdaQuery().eq(Bom::getUsage, BomUsage.STANDARD));
        Set<Long> current = currentIds(standard);
        standard.stream().filter(b -> current.contains(b.getId()))
                .forEach(b -> currentByMaterial.put(b.getMaterialId(), b));
        BigDecimal perTopUnit = BigDecimal.ONE.divide(top.getBaseQuantity(), MATH);
        return expand(top, perTopUnit, materials, units, operations, currentByMaterial,
                new HashSet<>(Set.of(top.getId())), 1);
    }

    private List<TreeNode> expand(Bom bom, BigDecimal multiplier, Map<Long, MaterialRef> materials,
                                  Map<String, UnitInfo> units, Map<Long, OperationOption> operations,
                                  Map<Long, Bom> currentByMaterial, Set<Long> path, int depth) {
        List<TreeNode> nodes = new ArrayList<>();
        for (Item item : loadItems(bom.getId())) {
            MaterialRef m = materials.get(item.materialId());
            OperationOption op = item.operationId() == null ? null : operations.get(item.operationId());
            BigDecimal standardQty = standard(item.quantity(), item.processLoss(), item.operationalLoss());
            BigDecimal quantity = standardQty == null ? null : round(standardQty.multiply(multiplier, MATH));
            Long childBomId = null;
            String childRevision = null;
            boolean noBom = false;
            String error = null;
            List<TreeNode> children = List.of();
            if (m != null && "PRODUCT".equals(m.type()) && item.materialId() != bom.getMaterialId()) {
                Bom child = currentByMaterial.get(item.materialId());
                if (child == null) {
                    noBom = true;
                } else if (path.contains(child.getId()) || depth >= MAX_DEPTH) {
                    error = "bom.tree.tooDeep";
                } else {
                    childBomId = child.getId();
                    childRevision = child.getRevision();
                    BigDecimal amount = quantity == null ? null : toBase(m, quantity, item.unit(), units);
                    BigDecimal base = toBase(m, child.getBaseQuantity(), child.getBaseUnit(), units);
                    if (amount == null || base == null) {
                        error = "bom.tree.unitNotConvertible";
                    } else {
                        Set<Long> next = new HashSet<>(path);
                        next.add(child.getId());
                        children = expand(child, amount.divide(base, MATH), materials, units, operations,
                                currentByMaterial, next, depth + 1);
                    }
                }
            }
            nodes.add(new TreeNode(item.materialId(), m == null ? null : m.code(), m == null ? null : m.name(),
                    m == null ? null : m.type(), op == null ? null : op.code(), quantity, item.unit(), childBomId,
                    childRevision, noBom, error, children));
        }
        return nodes;
    }

    @Transactional(readOnly = true)
    List<ChangeView> changes(long id) {
        load(id);
        return jdbc.sql("""
                        select action, source, changes::text, changed_by, changed_at from masterdata.bom_change_log
                        where bom_id = :id order by changed_at desc, id desc""")
                .param("id", id)
                .query((rs, i) -> new ChangeView(rs.getString(1), BomSource.valueOf(rs.getString(2)),
                        List.of(json.readValue(rs.getString(3), Change[].class)), rs.getString(4),
                        rs.getObject(5, OffsetDateTime.class)))
                .list();
    }

    // ---------- 保存 ----------

    @Transactional
    BomView create(CreateBom request) {
        Bom bom = new Bom();
        bom.setMaterialId(request.materialId());
        bom.setUsage(request.usage());
        bom.setSource(BomSource.MES);
        bom.setStatus(DataStatus.initial(request.activate()));
        apply(bom, request.revision(), request.baseQuantity(), request.baseUnit(), request.effectiveDate(),
                request.remark(), request.ext());
        List<Item> items = items(request.items());
        checkContent(bom, items);
        if (bom.getStatus() != DataStatus.DRAFT) {
            completeness(bom, items).requireIfNotDraft(bom.getStatus());
            checkActivatable(bom, items);
        }
        insert(bom);
        saveItems(bom.getId(), items);
        log(bom.getId(), "CREATE", List.of());
        BomView created = fullView(mapper.selectById(bom.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created));
        return created;
    }

    @Transactional
    BomView update(long id, UpdateBom request) {
        Bom bom = load(id);
        if (!bom.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        BomView before = fullView(bom);
        Snapshot old = snapshot(bom, loadItems(id));
        apply(bom, request.revision(), request.baseQuantity(), request.baseUnit(), request.effectiveDate(),
                request.remark(), request.ext());
        List<Item> items = items(request.items());
        checkContent(bom, items);
        // 启用、停用的版本改完也要是完整的；启用的版本引用的东西还要是启用的
        completeness(bom, items).requireIfNotDraft(bom.getStatus());
        if (bom.getStatus() == DataStatus.ACTIVE) {
            checkActivatable(bom, items);
        }
        try {
            if (mapper.updateById(bom) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.bom.revisionDuplicated", bom.getRevision());
        }
        deleteItems(id);
        saveItems(id, items);
        List<Change> diff = diff(old, snapshot(bom, items), materials());
        if (!diff.isEmpty()) {
            log(id, "UPDATE", diff);
        }
        BomView after = fullView(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, label(after), Map.of("before", before, "after", after));
        return after;
    }

    /**
     * 复制为新版本：行和替代料全部复制，新版本是草稿，生效日期是今天。可以复制给别的产品
     * （这时按新产品重新检查：要是产品类型、不能包含自己、不能成环）。
     */
    @Transactional
    BomView copy(long id, CopyBom request) {
        Bom source = load(id);
        Bom bom = new Bom();
        bom.setMaterialId(request.materialId() == null ? source.getMaterialId() : request.materialId());
        bom.setUsage(source.getUsage());
        bom.setSource(BomSource.MES);
        bom.setStatus(DataStatus.DRAFT);
        boolean sameProduct = bom.getMaterialId().equals(source.getMaterialId());
        apply(bom, request.revision(), source.getBaseQuantity(), source.getBaseUnit(), LocalDate.now(),
                source.getRemark(), source.getExt());
        // 换算不了的单位清掉，由用户在新版本里重新选（草稿可以先空着）：复制给别的产品时基本数量的单位可能不对；
        // 物料的基本单位也可能在原版本保存之后改过
        Map<String, UnitInfo> units = units();
        Map<Long, MaterialRef> materials = materials();
        MaterialRef target = materials.get(bom.getMaterialId());
        if (target != null && bom.getBaseUnit() != null && factor(target, bom.getBaseUnit(), units) == null) {
            bom.setBaseUnit(null);
        }
        List<Item> items = loadItems(id).stream().map(i -> new Item(i.operationId(), i.materialId(), i.quantity(),
                usableUnit(materials.get(i.materialId()), i.unit(), units), i.processLoss(), i.operationalLoss(),
                i.fixedLoss(), i.allowMix(), i.remark(), i.alternates().stream().map(a -> new Alternate(a.materialId(),
                        a.quantity(), usableUnit(materials.get(a.materialId()), a.unit(), units), a.processLoss(),
                        a.operationalLoss(), a.fixedLoss(), a.remark())).toList()))
                .toList();
        checkContent(bom, items);
        insert(bom);
        saveItems(bom.getId(), items);
        MaterialRef from = materials().get(source.getMaterialId());
        String copiedFrom = sameProduct ? source.getRevision()
                : (from == null ? source.getMaterialId() : from.code()) + "/" + source.getRevision();
        log(bom.getId(), "COPY", List.of(new Change("HEADER", "copiedFrom", null, copiedFrom)));
        BomView created = fullView(mapper.selectById(bom.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created),
                Map.of("after", created, "copiedFrom", id));
        return created;
    }

    @Transactional
    void delete(long id) {
        Bom bom = load(id);
        bom.getStatus().checkDeletable();
        BomView before = fullView(bom);
        deleteItems(id);
        jdbc.sql("delete from masterdata.bom_change_log where bom_id = :id").param("id", id).update();
        mapper.deleteById(bom);
        audit.record(ENTITY, id, AuditLog.DELETE, label(before), Map.of("before", before));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Bom> targets = ids.stream().distinct().map(this::load).toList();
        Map<Long, List<Item>> itemsOf = new HashMap<>();
        Completeness.Batch batch = Completeness.batch();
        for (Bom bom : targets) {
            List<Item> items = loadItems(bom.getId());
            itemsOf.put(bom.getId(), items);
            batch.add(labelOf(bom), completeness(bom, items));
        }
        batch.orThrow();
        for (Bom bom : targets) {
            if (bom.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            List<Item> items = itemsOf.get(bom.getId());
            // 物料类型、别的 BOM 可能在保存之后改过，启用时按现在的数据再检查一遍
            checkContent(bom, items);
            checkActivatable(bom, items);
            changeStatus(bom, DataStatus.ACTIVE, "ACTIVATE");
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Bom bom = load(id);
            if (bom.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            changeStatus(bom, bom.getStatus().deactivate(), "DEACTIVATE");
        }
    }

    // ---------- 内部模型 ----------

    /** 字段含义见 {@link ItemInput}。 */
    private record Item(Long operationId, long materialId, BigDecimal quantity, String unit, BigDecimal processLoss,
                        BigDecimal operationalLoss, BigDecimal fixedLoss, boolean allowMix, String remark,
                        List<Alternate> alternates) {

        /** 变更记录里区分"同一行"：工序 + 物料 */
        String key() {
            return operationId + "/" + materialId;
        }
    }

    private record Alternate(long materialId, BigDecimal quantity, String unit, BigDecimal processLoss,
                             BigDecimal operationalLoss, BigDecimal fixedLoss, String remark) {
    }

    private static List<Item> items(List<ItemInput> inputs) {
        return inputs.stream().map(i -> new Item(i.operationId(), i.materialId(), plain(i.quantity()),
                blankToNull(i.unit()), plain(i.processLoss()), plain(i.operationalLoss()), plain(i.fixedLoss()),
                Boolean.TRUE.equals(i.allowMix()), blankToNull(i.remark()),
                i.alternates() == null ? List.of() : i.alternates().stream().map(BomService::alternate).toList()))
                .toList();
    }

    private static Alternate alternate(AlternateInput a) {
        return new Alternate(a.materialId(), plain(a.quantity()), blankToNull(a.unit()), plain(a.processLoss()),
                plain(a.operationalLoss()), plain(a.fixedLoss()), blankToNull(a.remark()));
    }

    // ---------- 规则 ----------

    /** 保存时检查（草稿也要对）：产品、物料、工序、单位存在且能用，不重复，不成环。 */
    private void checkContent(Bom bom, List<Item> items) {
        Map<Long, MaterialRef> materials = materials();
        Map<String, UnitInfo> units = units();
        Map<Long, OperationOption> operations = operations();
        MaterialRef parent = materials.get(bom.getMaterialId());
        if (parent == null || !"PRODUCT".equals(parent.type())) {
            throw new BusinessException("masterdata.bom.productNotFound", String.valueOf(bom.getMaterialId()));
        }
        checkUnit(parent, bom.getBaseUnit(), units);
        checkRevision(bom);
        boolean standard = bom.getUsage() == BomUsage.STANDARD;
        Set<String> keys = new HashSet<>();
        for (Item item : items) {
            MaterialRef m = materials.get(item.materialId());
            if (m == null) {
                throw new BusinessException("masterdata.bom.materialNotFound", String.valueOf(item.materialId()));
            }
            if (item.operationId() != null && !operations.containsKey(item.operationId())) {
                throw new BusinessException("masterdata.bom.operationNotFound", String.valueOf(item.operationId()));
            }
            if (standard && item.materialId() == bom.getMaterialId()) {
                throw new BusinessException("masterdata.bom.selfReference", m.code());
            }
            if (!keys.add(item.key())) {
                throw new BusinessException("masterdata.bom.itemDuplicated", m.code());
            }
            checkUnit(m, item.unit(), units);
            Set<Long> alternates = new HashSet<>();
            for (Alternate a : item.alternates()) {
                MaterialRef alt = materials.get(a.materialId());
                if (alt == null) {
                    throw new BusinessException("masterdata.bom.materialNotFound", String.valueOf(a.materialId()));
                }
                if (a.materialId() == item.materialId() || !alternates.add(a.materialId())) {
                    throw new BusinessException("masterdata.bom.alternateDuplicated", m.code(), alt.code());
                }
                if (standard && a.materialId() == bom.getMaterialId()) {
                    throw new BusinessException("masterdata.bom.selfReference", alt.code());
                }
                checkUnit(alt, a.unit(), units);
            }
        }
        if (standard) {
            checkCycle(bom, items, materials);
        }
    }

    /** 单位要存在，并且能换算成物料的基本单位。 */
    private static void checkUnit(MaterialRef material, String unit, Map<String, UnitInfo> units) {
        if (unit == null) {
            return;
        }
        if (!units.containsKey(unit)) {
            throw new BusinessException("masterdata.bom.unitNotFound", unit);
        }
        if (factor(material, unit, units) == null) {
            throw new BusinessException("masterdata.bom.unitNotConvertible", material.code(), unit, material.unit());
        }
    }

    /**
     * 不能成环：顺着别的标准 BOM（所有版本，含替代料）从这张 BOM 的子项往下走，不能走回父项。
     * 例如电芯 BOM 包含正极卷，正极卷的 BOM 又包含电芯。
     */
    private void checkCycle(Bom bom, List<Item> items, Map<Long, MaterialRef> materials) {
        Map<Long, Set<Long>> edges = new HashMap<>();
        jdbc.sql("""
                        select b.material_id, i.material_id from masterdata.bom b
                        join masterdata.bom_item i on i.bom_id = b.id
                        where not b.deleted and b.usage = 'STANDARD' and b.id <> :self
                        union
                        select b.material_id, a.material_id from masterdata.bom b
                        join masterdata.bom_alternate a on a.bom_id = b.id
                        where not b.deleted and b.usage = 'STANDARD' and b.id <> :self""")
                .param("self", bom.getId() == null ? -1L : bom.getId())
                .query((rs, i) -> edges.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getLong(2)))
                .list();
        long parent = bom.getMaterialId();
        Set<Long> children = new LinkedHashSet<>();
        for (Item item : items) {
            children.add(item.materialId());
            item.alternates().forEach(a -> children.add(a.materialId()));
        }
        edges.computeIfAbsent(parent, k -> new HashSet<>()).addAll(children);
        // 广度优先找一条从父项出发回到父项的路径，报错时把路径列出来
        Map<Long, Long> from = new HashMap<>();
        Deque<Long> queue = new ArrayDeque<>(children);
        children.forEach(c -> from.put(c, parent));
        while (!queue.isEmpty()) {
            long node = queue.poll();
            if (node == parent) {
                List<String> path = new ArrayList<>();
                long at = parent;
                do {
                    path.addFirst(code(materials, at));
                    at = from.get(at);
                } while (at != parent);
                path.addFirst(code(materials, parent));
                throw new BusinessException("masterdata.bom.cycle", String.join(" → ", path));
            }
            for (long next : edges.getOrDefault(node, Set.of())) {
                if (!from.containsKey(next)) {
                    from.put(next, node);
                    queue.add(next);
                }
            }
        }
    }

    private void checkRevision(Bom bom) {
        boolean duplicated = mapper.exists(Wrappers.<Bom>lambdaQuery()
                .eq(Bom::getMaterialId, bom.getMaterialId()).eq(Bom::getUsage, bom.getUsage())
                .eq(Bom::getRevision, bom.getRevision())
                .ne(bom.getId() != null, Bom::getId, bom.getId()));
        if (duplicated) {
            throw BusinessException.conflict("masterdata.bom.revisionDuplicated", bom.getRevision());
        }
    }

    /** 启用前必填：基本单位、生效日期、至少一行、每行的工序 / 理论用量 / 单位、替代料的理论用量 / 单位。 */
    private static Completeness completeness(Bom bom, List<Item> items) {
        List<String> missing = missing(bom, !items.isEmpty(),
                items.stream().anyMatch(i -> i.operationId() == null),
                items.stream().anyMatch(i -> i.quantity() == null),
                items.stream().anyMatch(i -> i.unit() == null),
                items.stream().flatMap(i -> i.alternates().stream()).anyMatch(a -> a.quantity() == null),
                items.stream().flatMap(i -> i.alternates().stream()).anyMatch(a -> a.unit() == null));
        Completeness check = Completeness.check();
        missing.forEach(field -> check.require(field, "masterdata.bom.field." + field, null));
        return check;
    }

    private static List<String> missing(Bom bom, boolean hasItems, boolean noOperation, boolean noQuantity,
                                        boolean noUnit, boolean altNoQuantity, boolean altNoUnit) {
        List<String> fields = new ArrayList<>();
        if (bom.getBaseUnit() == null) {
            fields.add("baseUnit");
        }
        if (bom.getEffectiveDate() == null) {
            fields.add("effectiveDate");
        }
        if (!hasItems) {
            fields.add("items");
        }
        if (noOperation) {
            fields.add("itemOperation");
        }
        if (noQuantity) {
            fields.add("itemQuantity");
        }
        if (noUnit) {
            fields.add("itemUnit");
        }
        if (altNoQuantity) {
            fields.add("alternateQuantity");
        }
        if (altNoUnit) {
            fields.add("alternateUnit");
        }
        return fields;
    }

    /** 启用时：产品、物料、工序、单位都要是启用的。 */
    private void checkActivatable(Bom bom, List<Item> items) {
        Map<Long, MaterialRef> materials = materials();
        Map<String, UnitInfo> units = units();
        Map<Long, OperationOption> operations = operations();
        MaterialRef parent = materials.get(bom.getMaterialId());
        if (parent.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.bom.productNotActive", parent.code());
        }
        checkUnitActive(bom.getBaseUnit(), units);
        for (Item item : items) {
            MaterialRef m = materials.get(item.materialId());
            if (m.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.bom.materialNotActive", m.code());
            }
            OperationOption op = operations.get(item.operationId());
            if (op != null && op.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.bom.operationNotActive", op.code());
            }
            checkUnitActive(item.unit(), units);
            for (Alternate a : item.alternates()) {
                MaterialRef alt = materials.get(a.materialId());
                if (alt.status() != DataStatus.ACTIVE) {
                    throw new BusinessException("masterdata.bom.materialNotActive", alt.code());
                }
                checkUnitActive(a.unit(), units);
            }
        }
    }

    private static void checkUnitActive(String unit, Map<String, UnitInfo> units) {
        if (unit != null && units.get(unit).status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.bom.unitNotActive", unit);
        }
    }

    /** "当前使用"的版本：每个产品 + 用途里，已启用、生效日期不晚于今天的版本中，生效日期最晚、其次创建最晚的那个。 */
    private static Set<Long> currentIds(List<Bom> boms) {
        LocalDate today = LocalDate.now();
        Map<String, Bom> best = new HashMap<>();
        Comparator<Bom> newer = Comparator.comparing(Bom::getEffectiveDate)
                .thenComparing(Bom::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(Bom::getId);
        for (Bom b : boms) {
            if (b.getStatus() != DataStatus.ACTIVE || b.getEffectiveDate() == null
                    || b.getEffectiveDate().isAfter(today)) {
                continue;
            }
            best.merge(b.getMaterialId() + "/" + b.getUsage(), b, (x, y) -> newer.compare(x, y) >= 0 ? x : y);
        }
        Set<Long> ids = new HashSet<>();
        best.values().forEach(b -> ids.add(b.getId()));
        return ids;
    }

    // ---------- 用量计算 ----------

    /** 标准用量 = 理论用量 ÷ (1 − 工艺损耗率) ÷ (1 − 生产损耗率)，保留 6 位小数。 */
    static BigDecimal standard(BigDecimal quantity, BigDecimal processLoss, BigDecimal operationalLoss) {
        if (quantity == null) {
            return null;
        }
        BigDecimal result = quantity;
        for (BigDecimal loss : new BigDecimal[]{processLoss, operationalLoss}) {
            if (loss != null && loss.signum() > 0) {
                result = result.divide(BigDecimal.ONE.subtract(loss.divide(HUNDRED, MATH)), MATH);
            }
        }
        return round(result);
    }

    private static BigDecimal round(BigDecimal value) {
        return plain(value.setScale(6, RoundingMode.HALF_UP));
    }

    /** 1 个 unit = 多少个物料的基本单位；换算不了时为空。 */
    private static BigDecimal factor(MaterialRef material, String unit, Map<String, UnitInfo> units) {
        if (unit.equals(material.unit())) {
            return BigDecimal.ONE;
        }
        if (material.extraUnits().containsKey(unit)) {
            return material.extraUnits().get(unit);
        }
        UnitInfo from = units.get(unit);
        UnitInfo base = material.unit() == null ? null : units.get(material.unit());
        if (from != null && base != null && from.measurable() && base.measurable()
                && from.category().equals(base.category())) {
            return from.factor().divide(base.factor(), MATH);
        }
        return null;
    }

    /** 单位还能换算就保留，换算不了（或物料已经不在了）就清掉 */
    private static String usableUnit(MaterialRef material, String unit, Map<String, UnitInfo> units) {
        return unit == null || material == null || !units.containsKey(unit) || factor(material, unit, units) == null
                ? null : unit;
    }

    private static BigDecimal toBase(MaterialRef material, BigDecimal quantity, String unit,
                                     Map<String, UnitInfo> units) {
        if (quantity == null || unit == null) {
            return null;
        }
        BigDecimal f = factor(material, unit, units);
        return f == null ? null : quantity.multiply(f, MATH);
    }

    // ---------- 变更记录 ----------

    /** 比较用的快照：表头字段 + 行（按"工序 + 物料"区分）。 */
    private record Snapshot(Map<String, String> header, Map<String, Line> lines) {
    }

    private record Line(int lineNo, long materialId, Map<String, String> fields, Map<Long, Map<String, String>> alternates) {
    }

    private static Snapshot snapshot(Bom bom, List<Item> items) {
        Map<String, String> header = new LinkedHashMap<>();
        header.put("revision", bom.getRevision());
        header.put("baseQuantity", text(bom.getBaseQuantity()));
        header.put("baseUnit", bom.getBaseUnit());
        header.put("effectiveDate", bom.getEffectiveDate() == null ? null : bom.getEffectiveDate().toString());
        header.put("remark", bom.getRemark());
        Map<String, Line> lines = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("quantity", text(item.quantity()));
            fields.put("unit", item.unit());
            fields.put("processLoss", text(item.processLoss()));
            fields.put("operationalLoss", text(item.operationalLoss()));
            fields.put("fixedLoss", text(item.fixedLoss()));
            fields.put("allowMix", String.valueOf(item.allowMix()));
            fields.put("remark", item.remark());
            Map<Long, Map<String, String>> alternates = new LinkedHashMap<>();
            for (int k = 0; k < item.alternates().size(); k++) {
                Alternate a = item.alternates().get(k);
                Map<String, String> af = new LinkedHashMap<>();
                af.put("priority", String.valueOf(k + 1));
                af.put("quantity", text(a.quantity()));
                af.put("unit", a.unit());
                af.put("processLoss", text(a.processLoss()));
                af.put("operationalLoss", text(a.operationalLoss()));
                af.put("fixedLoss", text(a.fixedLoss()));
                af.put("remark", a.remark());
                alternates.put(a.materialId(), af);
            }
            lines.put(item.key(), new Line(lineNo(i), item.materialId(), fields, alternates));
        }
        return new Snapshot(header, lines);
    }

    private static List<Change> diff(Snapshot before, Snapshot after, Map<Long, MaterialRef> materials) {
        List<Change> changes = new ArrayList<>();
        compare("HEADER", before.header(), after.header(), changes);
        for (var entry : after.lines().entrySet()) {
            Line now = entry.getValue();
            Line old = before.lines().get(entry.getKey());
            String target = now.lineNo() + "/" + code(materials, now.materialId());
            if (old == null) {
                changes.add(new Change(target, "ADDED", null, summary(now.fields())));
                continue;
            }
            compare(target, old.fields(), now.fields(), changes);
            for (var alt : now.alternates().entrySet()) {
                String altTarget = target + "/" + code(materials, alt.getKey());
                Map<String, String> was = old.alternates().get(alt.getKey());
                if (was == null) {
                    changes.add(new Change(altTarget, "ADDED", null, summary(alt.getValue())));
                } else {
                    compare(altTarget, was, alt.getValue(), changes);
                }
            }
            for (var alt : old.alternates().entrySet()) {
                if (!now.alternates().containsKey(alt.getKey())) {
                    changes.add(new Change(target + "/" + code(materials, alt.getKey()), "REMOVED",
                            summary(alt.getValue()), null));
                }
            }
        }
        for (var entry : before.lines().entrySet()) {
            if (!after.lines().containsKey(entry.getKey())) {
                Line old = entry.getValue();
                changes.add(new Change(old.lineNo() + "/" + code(materials, old.materialId()), "REMOVED",
                        summary(old.fields()), null));
            }
        }
        return changes;
    }

    private static void compare(String target, Map<String, String> before, Map<String, String> after,
                                List<Change> changes) {
        after.forEach((field, value) -> {
            String old = before.get(field);
            if (!Objects.equals(old, value)) {
                changes.add(new Change(target, field, old, value));
            }
        });
    }

    /** 整行新增、删除时记的内容：用量和单位 */
    private static String summary(Map<String, String> fields) {
        return Stream.of(fields.get("quantity"), fields.get("unit")).filter(Objects::nonNull)
                .reduce((a, b) -> a + " " + b).orElse("");
    }

    private void log(long bomId, String action, List<Change> changes) {
        jdbc.sql("""
                        insert into masterdata.bom_change_log (bom_id, action, source, changes, changed_by)
                        values (:bom, :action, 'MES', cast(:changes as jsonb), :by)""")
                .param("bom", bomId).param("action", action).param("changes", json.writeValueAsString(changes))
                .param("by", CurrentUser.username()).update();
    }

    // ---------- 子表读写 ----------

    private static int lineNo(int index) {
        return (index + 1) * 10;
    }

    private void deleteItems(long bomId) {
        jdbc.sql("delete from masterdata.bom_alternate where bom_id = :id").param("id", bomId).update();
        jdbc.sql("delete from masterdata.bom_item where bom_id = :id").param("id", bomId).update();
    }

    private void saveItems(long bomId, List<Item> items) {
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            long itemId = jdbc.sql("""
                            insert into masterdata.bom_item (bom_id, line_no, operation_id, material_id, quantity, unit,
                                process_loss, operational_loss, fixed_loss, allow_mix, remark)
                            values (:bom, :line, :op, :material, :quantity, :unit, :processLoss, :operationalLoss,
                                :fixedLoss, :allowMix, :remark)
                            returning id""")
                    .param("bom", bomId).param("line", lineNo(i)).param("op", item.operationId())
                    .param("material", item.materialId()).param("quantity", item.quantity())
                    .param("unit", item.unit()).param("processLoss", item.processLoss())
                    .param("operationalLoss", item.operationalLoss()).param("fixedLoss", item.fixedLoss())
                    .param("allowMix", item.allowMix()).param("remark", item.remark())
                    .query(Long.class).single();
            int priority = 0;
            for (Alternate a : item.alternates()) {
                jdbc.sql("""
                                insert into masterdata.bom_alternate (bom_id, item_id, priority, material_id, quantity,
                                    unit, process_loss, operational_loss, fixed_loss, remark)
                                values (:bom, :item, :priority, :material, :quantity, :unit, :processLoss,
                                    :operationalLoss, :fixedLoss, :remark)""")
                        .param("bom", bomId).param("item", itemId).param("priority", ++priority)
                        .param("material", a.materialId()).param("quantity", a.quantity()).param("unit", a.unit())
                        .param("processLoss", a.processLoss()).param("operationalLoss", a.operationalLoss())
                        .param("fixedLoss", a.fixedLoss()).param("remark", a.remark())
                        .update();
            }
        }
    }

    private List<Item> loadItems(long bomId) {
        Map<Long, List<Alternate>> alternates = new HashMap<>();
        jdbc.sql("""
                        select item_id, material_id, quantity, unit, process_loss, operational_loss, fixed_loss, remark
                        from masterdata.bom_alternate where bom_id = :id order by item_id, priority""")
                .param("id", bomId)
                .query((rs, i) -> alternates.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Alternate(
                        rs.getLong(2), plain(rs.getBigDecimal(3)), rs.getString(4), plain(rs.getBigDecimal(5)),
                        plain(rs.getBigDecimal(6)), plain(rs.getBigDecimal(7)), rs.getString(8))))
                .list();
        return jdbc.sql("""
                        select id, operation_id, material_id, quantity, unit, process_loss, operational_loss,
                               fixed_loss, allow_mix, remark
                        from masterdata.bom_item where bom_id = :id order by line_no""")
                .param("id", bomId)
                .query((rs, i) -> new Item((Long) rs.getObject(2), rs.getLong(3), plain(rs.getBigDecimal(4)),
                        rs.getString(5), plain(rs.getBigDecimal(6)), plain(rs.getBigDecimal(7)),
                        plain(rs.getBigDecimal(8)), rs.getBoolean(9), rs.getString(10),
                        alternates.getOrDefault(rs.getLong(1), List.of())))
                .list();
    }

    // ---------- 引用的数据 ----------

    /** 物料（产品和物料类型，未删除的），带物料自己的单位换算。 */
    private record MaterialRef(long id, String code, String name, String spec, String type, DataStatus status,
                               String unit, String bomUnit, Map<String, BigDecimal> extraUnits) {
    }

    private Map<Long, MaterialRef> materials() {
        Map<Long, Map<String, BigDecimal>> extra = new HashMap<>();
        jdbc.sql("select material_id, uom_code, factor from masterdata.material_uom order by uom_code")
                .query((rs, i) -> extra.computeIfAbsent(rs.getLong(1), k -> new LinkedHashMap<>())
                        .put(rs.getString(2), rs.getBigDecimal(3)))
                .list();
        Map<Long, MaterialRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, code, name, spec, material_type, status, unit, bom_unit from masterdata.material
                        where material_type in ('PRODUCT', 'PURCHASED') and not deleted order by code""")
                .query((rs, i) -> new MaterialRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), DataStatus.valueOf(rs.getString(6)), rs.getString(7), rs.getString(8),
                        extra.getOrDefault(rs.getLong(1), Map.of())))
                .list().forEach(m -> result.put(m.id(), m));
        return result;
    }

    private Map<Long, OperationOption> operations() {
        Map<Long, OperationOption> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, code, names::text, status from masterdata.operation
                        where not deleted order by sort_order, code""")
                .query((rs, i) -> new OperationOption(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(o -> result.put(o.id(), o));
        return result;
    }

    /** 计量单位：factor 是对类别基准的系数，包装类为空。 */
    private record UnitInfo(String code, Map<String, String> names, String category, BigDecimal factor,
                            DataStatus status) {

        boolean measurable() {
            return category != null && !"PACKAGE".equals(category) && factor != null;
        }
    }

    private Map<String, UnitInfo> units() {
        Map<String, UnitInfo> result = new LinkedHashMap<>();
        jdbc.sql("select code, names::text, category, factor, status from masterdata.uom where not deleted order by code")
                .query((rs, i) -> new UnitInfo(rs.getString(1), names(rs.getString(2)), rs.getString(3),
                        rs.getBigDecimal(4), DataStatus.valueOf(rs.getString(5))))
                .list().forEach(u -> result.put(u.code(), u));
        return result;
    }

    // ---------- 内部 ----------

    private void insert(Bom bom) {
        try {
            mapper.insert(bom);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.bom.revisionDuplicated", bom.getRevision());
        }
    }

    private void changeStatus(Bom bom, DataStatus next, String action) {
        DataStatus before = bom.getStatus();
        bom.setStatus(next);
        if (mapper.updateById(bom) == 0) {
            throw BusinessException.staleVersion();
        }
        log(bom.getId(), action, List.of(new Change("HEADER", "status", before.name(), next.name())));
        audit.record(ENTITY, bom.getId(), AuditLog.UPDATE, labelOf(bom),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private Bom load(long id) {
        Bom bom = mapper.selectById(id);
        if (bom == null) {
            throw BusinessException.notFound("masterdata.bom.notFound", String.valueOf(id));
        }
        return bom;
    }

    private static void apply(Bom bom, String revision, BigDecimal baseQuantity, String baseUnit,
                              LocalDate effectiveDate, String remark, Map<String, Object> ext) {
        bom.setRevision(revision.strip());
        bom.setBaseQuantity(baseQuantity == null ? BigDecimal.ONE : plain(baseQuantity));
        bom.setBaseUnit(blankToNull(baseUnit));
        bom.setEffectiveDate(effectiveDate);
        bom.setRemark(blankToNull(remark));
        bom.setExt(ext == null ? Map.of() : ext);
    }

    private BomView fullView(Bom bom) {
        Map<Long, MaterialRef> materials = materials();
        Map<Long, OperationOption> operations = operations();
        List<Item> items = loadItems(bom.getId());
        List<ItemView> views = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            MaterialRef m = materials.get(item.materialId());
            OperationOption op = item.operationId() == null ? null : operations.get(item.operationId());
            List<AlternateView> alternates = new ArrayList<>();
            for (Alternate a : item.alternates()) {
                MaterialRef am = materials.get(a.materialId());
                alternates.add(new AlternateView(alternates.size() + 1, a.materialId(),
                        am == null ? null : am.code(), am == null ? null : am.name(),
                        am == null ? null : am.status(), a.quantity(), a.unit(), a.processLoss(),
                        a.operationalLoss(), a.fixedLoss(), standard(a.quantity(), a.processLoss(),
                        a.operationalLoss()), a.remark()));
            }
            views.add(new ItemView(lineNo(i), item.operationId(), op == null ? null : op.code(),
                    op == null ? Map.of() : op.names(), op == null ? null : op.status(), item.materialId(),
                    m == null ? null : m.code(), m == null ? null : m.name(), m == null ? null : m.type(),
                    m == null ? null : m.status(), item.quantity(), item.unit(), item.processLoss(),
                    item.operationalLoss(), item.fixedLoss(),
                    standard(item.quantity(), item.processLoss(), item.operationalLoss()), item.allowMix(),
                    item.remark(), alternates));
        }
        List<Bom> siblings = mapper.selectList(Wrappers.<Bom>lambdaQuery()
                .eq(Bom::getMaterialId, bom.getMaterialId()).eq(Bom::getUsage, bom.getUsage()));
        boolean current = currentIds(siblings).contains(bom.getId());
        return view(bom, materials.get(bom.getMaterialId()), current, completeness(bom, items).missingFields(),
                items.size(), views);
    }

    private static BomView view(Bom b, MaterialRef material, boolean current, List<String> missing, int itemCount,
                                List<ItemView> items) {
        return new BomView(b.getId(), b.getMaterialId(), material == null ? null : material.code(),
                material == null ? null : material.name(), material == null ? null : material.spec(), b.getUsage(),
                b.getRevision(), b.getBaseQuantity(), b.getBaseUnit(), b.getEffectiveDate(), b.getStatus(),
                b.getSource(), current, missing, itemCount, items, b.getRemark(), b.getExt(), b.getVersion(),
                b.getUpdatedBy(), b.getUpdatedAt());
    }

    private static String label(BomView v) {
        return v.materialCode() + "/" + v.usage() + "/" + v.revision();
    }

    private String labelOf(Bom bom) {
        MaterialRef m = materials().get(bom.getMaterialId());
        return (m == null ? String.valueOf(bom.getMaterialId()) : m.code()) + "/" + bom.getUsage() + "/"
                + bom.getRevision();
    }

    private static String code(Map<Long, MaterialRef> materials, long id) {
        MaterialRef m = materials.get(id);
        return m == null ? String.valueOf(id) : m.code();
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }

    private static String text(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    /** 数据库的 numeric 带着补齐的小数位（1.000000），返回前去掉 */
    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : new BigDecimal(value.stripTrailingZeros().toPlainString());
    }

    private static String blankToNull(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }
}
