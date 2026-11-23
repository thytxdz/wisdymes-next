package com.wisdytech.mes.masterdata.process;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.process.ProcessDtos.CopyVersion;
import com.wisdytech.mes.masterdata.process.ProcessDtos.CreateStandard;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessFormOptions;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessMaterial;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessOperation;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessParam;
import com.wisdytech.mes.masterdata.process.ProcessDtos.StandardItemInput;
import com.wisdytech.mes.masterdata.process.ProcessDtos.StandardItemView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.StandardView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.UpdateStandard;
import com.wisdytech.mes.masterdata.process.ProcessRefs.MaterialRef;
import com.wisdytech.mes.masterdata.process.ProcessRefs.OperationRef;
import com.wisdytech.mes.masterdata.process.ProcessRefs.ParamRef;
import com.wisdytech.mes.masterdata.route.ProductOperations;
import com.wisdytech.mes.masterdata.route.ProductOperations.OperationGroup;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.wisdytech.mes.masterdata.process.ProcessRefs.blankToNull;
import static com.wisdytech.mes.masterdata.process.ProcessRefs.plain;

/**
 * 工艺标准的业务规则（2026-11-21 决策）：
 * <ul>
 *   <li>一个工艺标准 = 一个产品 + 版本，定义产品在各工序的产品特性的标准
 *   （数值参数：下限 / 标准值 / 上限；是否、文本参数：期望值）；同一个产品各产线通用；</li>
 *   <li>只能放产品特性（过程特性、设备设定放配方）；同一个参数只能有一行；什么都没填的行不保存；</li>
 *   <li>启用前必填：生效日期、至少一行；标准里出现的工序，参与判定的产品特性都要有上限或下限（期望值）；
 *   启用时产品、工序要是启用的；</li>
 *   <li>启用后不能改，要改就复制出新版本；只有草稿能删除；可以复制给别的产品；</li>
 *   <li>同一产品里，已启用、生效日期不晚于今天的版本中最新的那个是生产时用的版本。</li>
 * </ul>
 */
@Service
class ProcessStandardService {

    static final String ENTITY = "masterdata.processStandard";

    private final ProcessStandardMapper mapper;
    private final ProcessRefs refs;
    private final ProductOperations productOperations;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    ProcessStandardService(ProcessStandardMapper mapper, ProcessRefs refs, ProductOperations productOperations,
                           AuditLog audit, JdbcClient jdbc) {
        this.mapper = mapper;
        this.refs = refs;
        this.productOperations = productOperations;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    /** 内部用的一行（只有填了东西的行） */
    private record Item(long paramId, BigDecimal lowerLimit, BigDecimal target, BigDecimal upperLimit,
                        String targetText, String remark) {
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<StandardView> list() {
        List<ProcessStandard> all = mapper.selectList(Wrappers.<ProcessStandard>lambdaQuery()
                .orderByDesc(ProcessStandard::getUpdatedAt));
        Map<Long, List<Item>> items = loadItems(null);
        Map<Long, MaterialRef> materials = refs.materials();
        Map<Long, ParamRef> params = refs.params();
        Set<Long> current = currentIds(all);
        return all.stream().map(s -> view(s, items.getOrDefault(s.getId(), List.of()), materials, params,
                current.contains(s.getId()), false)).toList();
    }

    @Transactional(readOnly = true)
    StandardView get(long id) {
        return fullView(load(id));
    }

    @Transactional(readOnly = true)
    ProcessFormOptions formOptions() {
        List<ProcessMaterial> products = refs.materials().values().stream().filter(m -> "PRODUCT".equals(m.type()))
                .map(m -> new ProcessMaterial(m.id(), m.code(), m.name(), m.spec(), m.type(), m.status())).toList();
        List<ProcessOperation> operations = refs.operations().values().stream()
                .map(o -> new ProcessOperation(o.id(), o.code(), o.names(), o.status())).toList();
        List<ProcessParam> params = refs.params().values().stream().filter(p -> p.product() || p.process())
                .map(ProcessStandardService::option).toList();
        return new ProcessFormOptions(products, operations, params, List.of());
    }

    @Transactional(readOnly = true)
    List<OperationGroup> operationGroups(long materialId) {
        return productOperations.groups(materialId);
    }

    static ProcessParam option(ParamRef p) {
        return new ProcessParam(p.id(), p.operationId(), p.paramType(), p.code(), p.names(), p.dataType(), p.unit(),
                p.decimals(), p.judge(), p.collectMode(), p.settingCode(), p.special());
    }

    // ---------- 保存 ----------

    @Transactional
    StandardView create(CreateStandard request) {
        ProcessStandard s = new ProcessStandard();
        s.setMaterialId(request.materialId());
        s.setStatus(DataStatus.initial(request.activate()));
        apply(s, request.revision(), request.effectiveDate(), request.remark(), request.ext());
        List<Item> items = items(request.items());
        checkContent(s, items);
        List<Long> specials = specials(request.specials());
        if (s.getStatus() != DataStatus.DRAFT) {
            completeness(s, items, refs.params()).requireIfNotDraft(s.getStatus());
            checkActivatable(s, items);
        }
        insert(s);
        saveItems(s.getId(), items);
        saveSpecials(s.getId(), specials);
        StandardView created = fullView(mapper.selectById(s.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created));
        return created;
    }

    @Transactional
    StandardView update(long id, UpdateStandard request) {
        ProcessStandard s = load(id);
        if (!s.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        StandardView before = fullView(s);
        ProcessRefs.requireDraft(s.getStatus(), label(before));
        apply(s, request.revision(), request.effectiveDate(), request.remark(), request.ext());
        List<Item> items = items(request.items());
        checkContent(s, items);
        List<Long> specials = specials(request.specials());
        try {
            if (mapper.updateById(s) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.process.revisionDuplicated", s.getRevision());
        }
        deleteItems(id);
        saveItems(id, items);
        saveSpecials(id, specials);
        StandardView after = fullView(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, label(after), Map.of("before", before, "after", after));
        return after;
    }

    /** 复制为新版本（升版），也可以复制给别的产品：参数和产品无关，原样复制。 */
    @Transactional
    StandardView copy(long id, CopyVersion request) {
        ProcessStandard source = load(id);
        ProcessStandard s = new ProcessStandard();
        s.setMaterialId(request.materialId() == null ? source.getMaterialId() : request.materialId());
        s.setStatus(DataStatus.DRAFT);
        apply(s, request.revision(), LocalDate.now(), source.getRemark(), source.getExt());
        List<Item> items = loadItems(id).getOrDefault(id, List.of());
        checkContent(s, items);
        insert(s);
        saveItems(s.getId(), items);
        saveSpecials(s.getId(), loadSpecials(id));
        StandardView created = fullView(mapper.selectById(s.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created, "copiedFrom", id));
        return created;
    }

    @Transactional
    void delete(long id) {
        ProcessStandard s = load(id);
        s.getStatus().checkDeletable();
        StandardView before = fullView(s);
        deleteItems(id);
        mapper.deleteById(s);
        audit.record(ENTITY, id, AuditLog.DELETE, label(before), Map.of("before", before));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<ProcessStandard> targets = ids.stream().distinct().map(this::load).toList();
        Map<Long, List<Item>> items = loadItems(null);
        Map<Long, ParamRef> params = refs.params();
        Completeness.Batch batch = Completeness.batch();
        for (ProcessStandard s : targets) {
            batch.add(labelOf(s), completeness(s, items.getOrDefault(s.getId(), List.of()), params));
        }
        batch.orThrow();
        for (ProcessStandard s : targets) {
            if (s.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            List<Item> list = items.getOrDefault(s.getId(), List.of());
            // 工序参数可能在保存之后改过，启用时按现在的数据再检查一遍
            checkContent(s, list);
            checkActivatable(s, list);
            changeStatus(s, DataStatus.ACTIVE);
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            ProcessStandard s = load(id);
            if (s.getStatus() != DataStatus.INACTIVE) {
                changeStatus(s, s.getStatus().deactivate());
            }
        }
    }

    // ---------- 规则 ----------

    /** 入参转成内部的行：去掉什么都没填的行；数值参数只留数值，是否 / 文本参数只留期望值。 */
    private List<Item> items(List<StandardItemInput> inputs) {
        Map<Long, ParamRef> params = refs.params();
        List<Item> result = new ArrayList<>();
        for (StandardItemInput i : inputs) {
            ParamRef p = params.get(i.paramId());
            if (p == null) {
                throw new BusinessException("masterdata.process.paramNotFound", String.valueOf(i.paramId()));
            }
            boolean number = p.number();
            Item item = new Item(i.paramId(), number ? plain(i.lowerLimit()) : null, number ? plain(i.target()) : null,
                    number ? plain(i.upperLimit()) : null, number ? null : blankToNull(i.targetText()),
                    blankToNull(i.remark()));
            if (item.lowerLimit() != null || item.target() != null || item.upperLimit() != null
                    || item.targetText() != null || item.remark() != null) {
                result.add(item);
            }
        }
        return result;
    }

    /** 保存时检查（草稿也要对）：产品存在，版本不重复；参数是产品类参数、不重复、范围对、是否参数的期望值是 true / false。 */
    private void checkContent(ProcessStandard s, List<Item> items) {
        MaterialRef product = refs.materials().get(s.getMaterialId());
        if (product == null || !"PRODUCT".equals(product.type())) {
            throw new BusinessException("masterdata.process.productNotFound", String.valueOf(s.getMaterialId()));
        }
        checkRevision(s);
        Map<Long, ParamRef> params = refs.params();
        Set<Long> seen = new HashSet<>();
        for (Item item : items) {
            ParamRef p = params.get(item.paramId());
            if (!p.product()) {
                throw new BusinessException("masterdata.processStandard.paramNotAllowed", p.code());
            }
            if (!seen.add(item.paramId())) {
                throw new BusinessException("masterdata.process.paramDuplicated", p.code());
            }
            if (!ProcessRefs.rangeValid(item.lowerLimit(), item.target(), item.upperLimit())) {
                throw new BusinessException("masterdata.process.rangeInvalid", p.code());
            }
            if ("BOOLEAN".equals(p.dataType()) && item.targetText() != null
                    && !Set.of("true", "false").contains(item.targetText())) {
                throw new BusinessException("masterdata.process.booleanInvalid", p.code());
            }
        }
    }

    private void checkRevision(ProcessStandard s) {
        boolean duplicated = mapper.exists(Wrappers.<ProcessStandard>lambdaQuery()
                .eq(ProcessStandard::getMaterialId, s.getMaterialId()).eq(ProcessStandard::getRevision, s.getRevision())
                .ne(s.getId() != null, ProcessStandard::getId, s.getId()));
        if (duplicated) {
            throw BusinessException.conflict("masterdata.process.revisionDuplicated", s.getRevision());
        }
    }

    /**
     * 启用前必填：生效日期、至少一行；标准里出现的工序，参与判定的结果参数都要有上限或下限
     * （是否 / 文本参数要有期望值）。
     */
    private static Completeness completeness(ProcessStandard s, List<Item> items, Map<Long, ParamRef> params) {
        return Completeness.check()
                .require("effectiveDate", "masterdata.processStandard.field.effectiveDate", s.getEffectiveDate())
                .require("items", "masterdata.processStandard.field.items", items.isEmpty() ? null : Boolean.TRUE)
                .require("judgeLimits", "masterdata.processStandard.field.judgeLimits",
                        missingJudge(items, params).isEmpty() ? Boolean.TRUE : null);
    }

    /** 标准里出现的工序中，参与判定、但没填上下限（期望值）的结果参数 */
    private static List<String> missingJudge(List<Item> items, Map<Long, ParamRef> params) {
        Map<Long, Item> byParam = new HashMap<>();
        Set<Long> operations = new HashSet<>();
        for (Item item : items) {
            byParam.put(item.paramId(), item);
            ParamRef p = params.get(item.paramId());
            if (p != null) {
                operations.add(p.operationId());
            }
        }
        List<String> missing = new ArrayList<>();
        for (ParamRef p : params.values()) {
            if (!p.judge() || !operations.contains(p.operationId())) {
                continue;
            }
            Item item = byParam.get(p.id());
            boolean limited = item != null && (p.number() ? item.lowerLimit() != null || item.upperLimit() != null
                    : item.targetText() != null);
            if (!limited) {
                missing.add(p.code());
            }
        }
        return missing;
    }

    /** 启用时：产品、标准里的工序都要是启用的。 */
    private void checkActivatable(ProcessStandard s, List<Item> items) {
        MaterialRef product = refs.materials().get(s.getMaterialId());
        if (product.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.process.productNotActive", product.code());
        }
        Map<Long, ParamRef> params = refs.params();
        Map<Long, OperationRef> operations = refs.operations();
        for (Item item : items) {
            OperationRef op = operations.get(params.get(item.paramId()).operationId());
            if (op.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.process.operationNotActive", op.code());
            }
        }
    }

    private static Set<Long> currentIds(List<ProcessStandard> all) {
        return ProcessRefs.currentIds(all, s -> String.valueOf(s.getMaterialId()), ProcessStandard::getStatus,
                ProcessStandard::getEffectiveDate, ProcessStandard::getCreatedAt, ProcessStandard::getId);
    }

    // ---------- 子表读写 ----------

    /** 删除行和特殊特性（保存时整体重写、删除工艺标准时都用） */
    private void deleteItems(long id) {
        jdbc.sql("delete from masterdata.process_standard_item where standard_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.process_standard_special where standard_id = :id").param("id", id).update();
    }

    /** 特殊特性：只能标产品特性和过程特性，去重 */
    private List<Long> specials(List<Long> ids) {
        if (ids == null) {
            return List.of();
        }
        Map<Long, ParamRef> params = refs.params();
        for (Long id : ids) {
            ParamRef p = params.get(id);
            if (p == null) {
                throw new BusinessException("masterdata.process.paramNotFound", String.valueOf(id));
            }
            if (!p.product() && !p.process()) {
                throw new BusinessException("masterdata.processStandard.specialNotAllowed", p.code());
            }
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private void saveSpecials(long id, List<Long> specials) {
        for (Long param : specials) {
            jdbc.sql("insert into masterdata.process_standard_special (standard_id, param_id) values (:s, :p)")
                    .param("s", id).param("p", param).update();
        }
    }

    private List<Long> loadSpecials(long id) {
        return jdbc.sql("select param_id from masterdata.process_standard_special where standard_id = :id order by param_id")
                .param("id", id).query(Long.class).list();
    }

    private void saveItems(long id, List<Item> items) {
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            jdbc.sql("""
                            insert into masterdata.process_standard_item (standard_id, param_id, lower_limit, target,
                                upper_limit, target_text, remark, sort_order)
                            values (:standard, :param, :lower, :target, :upper, :text, :remark, :sort)""")
                    .param("standard", id).param("param", item.paramId()).param("lower", item.lowerLimit())
                    .param("target", item.target()).param("upper", item.upperLimit())
                    .param("text", item.targetText()).param("remark", item.remark()).param("sort", i)
                    .update();
        }
    }

    /** standardId 为空时取全部 */
    private Map<Long, List<Item>> loadItems(Long standardId) {
        Map<Long, List<Item>> result = new HashMap<>();
        jdbc.sql("""
                        select standard_id, param_id, lower_limit, target, upper_limit, target_text, remark
                        from masterdata.process_standard_item
                        where (cast(:id as bigint) is null or standard_id = :id) order by standard_id, sort_order""")
                .param("id", standardId)
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Item(
                        rs.getLong(2), plain(rs.getBigDecimal(3)), plain(rs.getBigDecimal(4)),
                        plain(rs.getBigDecimal(5)), rs.getString(6), rs.getString(7))))
                .list();
        return result;
    }

    // ---------- 内部 ----------

    private void insert(ProcessStandard s) {
        try {
            mapper.insert(s);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.process.revisionDuplicated", s.getRevision());
        }
    }

    private void changeStatus(ProcessStandard s, DataStatus next) {
        DataStatus before = s.getStatus();
        s.setStatus(next);
        if (mapper.updateById(s) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, s.getId(), AuditLog.UPDATE, labelOf(s),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private ProcessStandard load(long id) {
        ProcessStandard s = mapper.selectById(id);
        if (s == null) {
            throw BusinessException.notFound("masterdata.processStandard.notFound", String.valueOf(id));
        }
        return s;
    }

    private static void apply(ProcessStandard s, String revision, LocalDate effectiveDate, String remark,
                              Map<String, Object> ext) {
        s.setRevision(revision.strip());
        s.setEffectiveDate(effectiveDate);
        s.setRemark(blankToNull(remark));
        s.setExt(ext == null ? Map.of() : ext);
    }

    private StandardView fullView(ProcessStandard s) {
        List<ProcessStandard> siblings = mapper.selectList(Wrappers.<ProcessStandard>lambdaQuery()
                .eq(ProcessStandard::getMaterialId, s.getMaterialId()));
        return view(s, loadItems(s.getId()).getOrDefault(s.getId(), List.of()), refs.materials(), refs.params(),
                currentIds(siblings).contains(s.getId()), true);
    }

    private StandardView view(ProcessStandard s, List<Item> items, Map<Long, MaterialRef> materials,
                              Map<Long, ParamRef> params, boolean current, boolean withItems) {
        MaterialRef m = materials.get(s.getMaterialId());
        Set<Long> operations = new LinkedHashSet<>();
        List<StandardItemView> views = new ArrayList<>();
        for (Item item : items) {
            ParamRef p = params.get(item.paramId());
            long operationId = p == null ? 0 : p.operationId();
            operations.add(operationId);
            views.add(new StandardItemView(item.paramId(), operationId, item.lowerLimit(), item.target(),
                    item.upperLimit(), item.targetText(), item.remark()));
        }
        return new StandardView(s.getId(), s.getMaterialId(), m == null ? null : m.code(),
                m == null ? null : m.name(), m == null ? null : m.spec(), s.getRevision(), s.getEffectiveDate(),
                s.getStatus(), current, completeness(s, items, params).missingFields(), items.size(), operations.size(),
                withItems ? views : List.of(), withItems ? loadSpecials(s.getId()) : List.of(), s.getRemark(), s.getExt(), s.getVersion(), s.getUpdatedBy(),
                s.getUpdatedAt());
    }

    private static String label(StandardView v) {
        return v.materialCode() + "/" + v.revision();
    }

    private String labelOf(ProcessStandard s) {
        MaterialRef m = refs.materials().get(s.getMaterialId());
        return (m == null ? String.valueOf(s.getMaterialId()) : m.code()) + "/" + s.getRevision();
    }
}
