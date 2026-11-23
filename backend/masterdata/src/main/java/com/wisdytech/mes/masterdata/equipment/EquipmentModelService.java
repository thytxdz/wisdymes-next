package com.wisdytech.mes.masterdata.equipment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.CreateEquipmentModel;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.EquipmentModelView;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.ModelFormOptions;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.ModelOperation;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.ModelSupplier;
import com.wisdytech.mes.masterdata.equipment.EquipmentModelDtos.UpdateEquipmentModel;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 设备型号的业务规则（2026-11-21 决策）：
 * <ul>
 *   <li>一个型号可以做多道工序（例如同一型号的 OCV 测试仪做 OCV1 和 OCV2）；</li>
 *   <li>厂家选供应商：新选的供应商要是启用的、类型里有"设备"（和物料选供应商的规则一样，已经选了的不受影响）；</li>
 *   <li>启用前必填：名称、至少一道工序；启用时工序要是启用的；</li>
 *   <li>被配方用到的工序不能从型号上去掉；被配方用到的型号不能删除。</li>
 * </ul>
 */
@Service
class EquipmentModelService {

    static final String ENTITY = "masterdata.equipmentModel";
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final EquipmentModelMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ModelAlarms alarms;

    EquipmentModelService(EquipmentModelMapper mapper, AuditLog audit, JdbcClient jdbc, JsonMapper json,
                          ModelAlarms alarms) {
        this.alarms = alarms;
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
        this.json = json;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<EquipmentModelView> list() {
        Refs refs = refs();
        Map<Long, List<Long>> operations = modelOperations(null);
        Map<Long, Integer> alarmCounts = alarms.counts();
        return mapper.selectList(Wrappers.<EquipmentModel>lambdaQuery().orderByAsc(EquipmentModel::getCode)).stream()
                .map(x -> view(x, operations.getOrDefault(x.getId(), List.of()), refs,
                        alarmCounts.getOrDefault(x.getId(), 0), List.of())).toList();
    }

    @Transactional(readOnly = true)
    EquipmentModelView get(long id) {
        List<EquipmentModelDtos.AlarmView> list = alarms.of(id);
        return view(load(id), modelOperations(id).getOrDefault(id, List.of()), refs(), list.size(), list);
    }

    @Transactional(readOnly = true)
    ModelFormOptions formOptions() {
        Refs refs = refs();
        List<ModelSupplier> suppliers = refs.suppliers().values().stream()
                .filter(SupplierRef::equipment)
                .map(s -> new ModelSupplier(s.id(), s.code(), s.name(), s.status())).toList();
        return new ModelFormOptions(List.copyOf(refs.operations().values()), suppliers);
    }

    // ---------- 保存 ----------

    @Transactional
    EquipmentModelView create(CreateEquipmentModel r) {
        if (existsByCode(r.code())) {
            throw BusinessException.conflict("masterdata.equipmentModel.codeDuplicated", r.code());
        }
        EquipmentModel x = new EquipmentModel();
        x.setCode(r.code().strip());
        x.setStatus(DataStatus.initial(r.activate()));
        Refs refs = refs();
        x.setCategory(r.category() == null ? EquipmentCategory.PRODUCTION : r.category());
        apply(x, r.name(), r.supplierId(), r.remark(), r.ext(), refs);
        List<Long> operations = operations(r.operationIds(), refs);
        completeness(x, operations).requireIfNotDraft(x.getStatus());
        if (x.getStatus() == DataStatus.ACTIVE) {
            checkOperationsActive(operations, refs);
        }
        try {
            mapper.insert(x);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.equipmentModel.codeDuplicated", r.code());
        }
        saveOperations(x.getId(), operations);
        alarms.save(x.getId(), r.alarms());
        EquipmentModelView created = get(x.getId());
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    EquipmentModelView update(long id, UpdateEquipmentModel r) {
        EquipmentModel x = load(id);
        if (!x.getVersion().equals(r.version())) {
            throw BusinessException.staleVersion();
        }
        EquipmentModelView before = get(id);
        String code = r.code().strip();
        if (!x.getCode().equals(code)) {
            x.getStatus().checkCodeChangeable();
            if (existsByCode(code)) {
                throw BusinessException.conflict("masterdata.equipmentModel.codeDuplicated", code);
            }
            x.setCode(code);
        }
        Refs refs = refs();
        x.setCategory(r.category() == null ? EquipmentCategory.PRODUCTION : r.category());
        apply(x, r.name(), r.supplierId(), r.remark(), r.ext(), refs);
        List<Long> operations = operations(r.operationIds(), refs);
        checkRemovedOperations(x, before.operations().stream().map(ModelOperation::id).toList(), operations, refs);
        completeness(x, operations).requireIfNotDraft(x.getStatus());
        if (x.getStatus() == DataStatus.ACTIVE) {
            checkOperationsActive(operations, refs);
        }
        try {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.equipmentModel.codeDuplicated", code);
        }
        jdbc.sql("delete from masterdata.equipment_model_operation where model_id = :id").param("id", id).update();
        saveOperations(id, operations);
        alarms.save(id, r.alarms());
        EquipmentModelView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        EquipmentModel x = load(id);
        x.getStatus().checkDeletable();
        boolean used = jdbc.sql("""
                        select exists (select 1 from masterdata.recipe where equipment_model_id = :id and not deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (used) {
            throw BusinessException.conflict("masterdata.equipmentModel.usedByRecipe", x.getCode());
        }
        boolean usedByEquipment = jdbc.sql("""
                        select exists (select 1 from masterdata.equipment where model_id = :id and not deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (usedByEquipment) {
            throw BusinessException.conflict("masterdata.equipmentModel.usedByEquipment", x.getCode());
        }
        EquipmentModelView before = get(id);
        jdbc.sql("delete from masterdata.equipment_model_operation where model_id = :id").param("id", id).update();
        alarms.removeAll(id);
        mapper.deleteById(x);
        audit.record(ENTITY, id, AuditLog.DELETE, x.getCode(), Map.of("before", before));
    }

    /** 批量启用：有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<EquipmentModel> targets = ids.stream().distinct().map(this::load).toList();
        Map<Long, List<Long>> operations = modelOperations(null);
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(x -> batch.add(x.getCode(), completeness(x, operations.getOrDefault(x.getId(), List.of()))));
        batch.orThrow();
        Refs refs = refs();
        for (EquipmentModel x : targets) {
            if (x.getStatus() != DataStatus.ACTIVE) {
                checkOperationsActive(operations.getOrDefault(x.getId(), List.of()), refs);
                changeStatus(x, DataStatus.ACTIVE);
            }
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            EquipmentModel x = load(id);
            if (x.getStatus() != DataStatus.INACTIVE) {
                changeStatus(x, x.getStatus().deactivate());
            }
        }
    }

    // ---------- 规则 ----------

    /** 启用前必填：名称；生产类型号还要至少一道工序。 */
    private static Completeness completeness(EquipmentModel x, List<Long> operations) {
        boolean needsOperation = x.getCategory() == EquipmentCategory.PRODUCTION;
        return Completeness.check()
                .require("name", "masterdata.equipmentModel.field.name", x.getName())
                .require("operationIds", "masterdata.equipmentModel.field.operation",
                        needsOperation && operations.isEmpty() ? null : Boolean.TRUE);
    }

    /** 厂家：新选的供应商要存在、是启用的、类型里有"设备"；没换就不再检查（供应商后来停用了也不影响） */
    private static void apply(EquipmentModel x, String name, Long supplierId, String remark, Map<String, Object> ext,
                              Refs refs) {
        if (supplierId != null && !Objects.equals(supplierId, x.getSupplierId())) {
            SupplierRef s = refs.suppliers().get(supplierId);
            if (s == null) {
                throw new BusinessException("masterdata.equipmentModel.supplierNotFound", String.valueOf(supplierId));
            }
            if (s.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.equipmentModel.supplierNotActive", s.code());
            }
            if (!s.equipment()) {
                throw new BusinessException("masterdata.equipmentModel.supplierNotEquipment", s.code());
            }
        }
        x.setName(text(name));
        x.setSupplierId(supplierId);
        x.setRemark(text(remark));
        x.setExt(ext == null ? Map.of() : ext);
    }

    /** 工序：要存在，去重，保持选择的先后 */
    private static List<Long> operations(List<Long> ids, Refs refs) {
        if (ids == null) {
            return List.of();
        }
        for (Long id : ids) {
            if (!refs.operations().containsKey(id)) {
                throw new BusinessException("masterdata.equipmentModel.operationNotFound", String.valueOf(id));
            }
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static void checkOperationsActive(List<Long> operations, Refs refs) {
        for (Long id : operations) {
            ModelOperation op = refs.operations().get(id);
            if (op.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.equipmentModel.operationNotActive", op.code());
            }
        }
    }

    /** 被配方用到的工序不能从型号上去掉；这个型号的设备挂着做这道工序的工位时也不能去掉 */
    private void checkRemovedOperations(EquipmentModel x, List<Long> before, List<Long> after, Refs refs) {
        Set<Long> removed = new LinkedHashSet<>(before);
        after.forEach(removed::remove);
        if (removed.isEmpty()) {
            return;
        }
        List<Long> used = jdbc.sql("""
                        select distinct operation_id from masterdata.recipe
                        where equipment_model_id = :model and operation_id in (:ops) and not deleted""")
                .param("model", x.getId()).param("ops", removed).query(Long.class).list();
        if (!used.isEmpty()) {
            ModelOperation op = refs.operations().get(used.getFirst());
            throw BusinessException.conflict("masterdata.equipmentModel.operationLocked", x.getCode(),
                    op == null ? String.valueOf(used.getFirst()) : op.code());
        }
        List<String> mounted = jdbc.sql("""
                        select distinct e.code from masterdata.equipment e
                        join masterdata.equipment_station es on es.equipment_id = e.id
                        join masterdata.plant_unit s on s.id = es.station_id
                        where e.model_id = :model and not e.deleted and s.operation_id in (:ops) order by e.code""")
                .param("model", x.getId()).param("ops", removed).query(String.class).list();
        if (!mounted.isEmpty()) {
            throw BusinessException.conflict("masterdata.equipmentModel.operationMounted", x.getCode(),
                    String.join("、", mounted));
        }
    }

    // ---------- 读写 ----------

    private void saveOperations(long id, List<Long> operations) {
        for (int i = 0; i < operations.size(); i++) {
            jdbc.sql("""
                            insert into masterdata.equipment_model_operation (model_id, operation_id, sort_order)
                            values (:m, :o, :s)""")
                    .param("m", id).param("o", operations.get(i)).param("s", i).update();
        }
    }

    /** modelId 为空时取全部 */
    private Map<Long, List<Long>> modelOperations(Long modelId) {
        Map<Long, List<Long>> result = new HashMap<>();
        jdbc.sql("""
                        select model_id, operation_id from masterdata.equipment_model_operation
                        where (cast(:id as bigint) is null or model_id = :id) order by model_id, sort_order""")
                .param("id", modelId)
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        return result;
    }

    private void changeStatus(EquipmentModel x, DataStatus next) {
        DataStatus before = x.getStatus();
        x.setStatus(next);
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.getId(), AuditLog.UPDATE, x.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    // ---------- 引用的数据 ----------

    private record SupplierRef(long id, String code, String name, DataStatus status, boolean equipment) {
    }

    private record Refs(Map<Long, ModelOperation> operations, Map<Long, SupplierRef> suppliers) {
    }

    private Refs refs() {
        Map<Long, ModelOperation> operations = new LinkedHashMap<>();
        jdbc.sql("select id, code, names::text, status from masterdata.operation where not deleted order by sort_order, code")
                .query((rs, i) -> new ModelOperation(rs.getLong(1), rs.getString(2),
                        json.readValue(rs.getString(3), NAMES), DataStatus.valueOf(rs.getString(4))))
                .list().forEach(o -> operations.put(o.id(), o));
        Map<Long, SupplierRef> suppliers = new LinkedHashMap<>();
        jdbc.sql("""
                        select s.id, s.code, s.name, s.status,
                               exists (select 1 from masterdata.supplier_type t
                                       where t.supplier_id = s.id and t.supplier_type = 'EQUIPMENT')
                        from masterdata.supplier s where not s.deleted order by s.code""")
                .query((rs, i) -> new SupplierRef(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4)), rs.getBoolean(5)))
                .list().forEach(s -> suppliers.put(s.id(), s));
        return new Refs(operations, suppliers);
    }

    private static EquipmentModelView view(EquipmentModel x, List<Long> operationIds, Refs refs, int alarmCount,
                                           List<EquipmentModelDtos.AlarmView> alarmList) {
        SupplierRef s = x.getSupplierId() == null ? null : refs.suppliers().get(x.getSupplierId());
        List<ModelOperation> operations = operationIds.stream().map(refs.operations()::get)
                .filter(Objects::nonNull).toList();
        return new EquipmentModelView(x.getId(), x.getCode(), x.getName(), x.getCategory(), x.getSupplierId(),
                s == null ? null : s.code(), s == null ? null : s.name(), operations, alarmCount, alarmList,
                x.getStatus(),
                completeness(x, operationIds).missingFields(), x.getRemark(), x.getExt(), x.getVersion(),
                x.getUpdatedBy(), x.getUpdatedAt());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<EquipmentModel>lambdaQuery().eq(EquipmentModel::getCode, code.strip()));
    }

    private EquipmentModel load(long id) {
        EquipmentModel x = mapper.selectById(id);
        if (x == null) {
            throw BusinessException.notFound("masterdata.equipmentModel.notFound", id);
        }
        return x;
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
