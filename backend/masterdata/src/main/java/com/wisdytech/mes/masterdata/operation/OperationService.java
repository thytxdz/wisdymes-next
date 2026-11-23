package com.wisdytech.mes.masterdata.operation;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.operation.OperationDtos.CreateOperation;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ImportResult;
import com.wisdytech.mes.masterdata.operation.OperationDtos.OperationOption;
import com.wisdytech.mes.masterdata.operation.OperationDtos.OperationView;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ParamInput;
import com.wisdytech.mes.masterdata.operation.OperationDtos.ParamView;
import com.wisdytech.mes.masterdata.operation.OperationDtos.StationRef;
import com.wisdytech.mes.masterdata.operation.OperationDtos.UpdateOperation;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 工序的业务规则（2026-11-19 决策）：
 * <ul>
 *   <li>名称是"启用前必填"；编码只有草稿能改；</li>
 *   <li>所属工段必须是工厂结构里的工段；启用的工序只能挂启用的工段；</li>
 *   <li>参数随工序一起保存，同一道工序里参数编码唯一，每个参数都要有名称；
 *   启用过的工序，已有参数的编码、类型、数据类型不能改（生产数据已经按它记录），要改就新建参数；</li>
 *   <li>只对某类参数有意义的字段（判定、SPC、数据来源只有产品结果参数；采集方式、对应设定参数只有设备过程参数；
 *   单位、小数位只有数值），其他情况填了也不保存；</li>
 *   <li>还有启用的工位在做、或者启用的工艺流程在用这道工序时不能停用；有工位或工艺流程引用时不能删除，只有草稿能删除。</li>
 * </ul>
 */
@Service
class OperationService {

    static final String ENTITY = "masterdata.operation";

    private final OperationMapper mapper;
    private final OperationParamMapper params;
    private final OperationNgCodes ngCodes;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final Dictionaries dictionaries;

    OperationService(OperationMapper mapper, OperationParamMapper params, AuditLog audit, JdbcClient jdbc,
                     Dictionaries dictionaries,
                     OperationNgCodes ngCodes) {
        this.ngCodes = ngCodes;
        this.mapper = mapper;
        this.params = params;
        this.audit = audit;
        this.jdbc = jdbc;
        this.dictionaries = dictionaries;
    }

    @Transactional(readOnly = true)
    List<OperationView> list() {
        List<Operation> operations = mapper.selectList(Wrappers.<Operation>lambdaQuery()
                .orderByAsc(Operation::getSortOrder).orderByAsc(Operation::getCode));
        Map<Long, Map<ParamType, Integer>> counts = new HashMap<>();
        jdbc.sql("select operation_id, param_type, count(*) as n from masterdata.operation_param group by 1, 2")
                .query((rs, i) -> {
                    counts.computeIfAbsent(rs.getLong(1), k -> new EnumMap<>(ParamType.class))
                            .put(ParamType.valueOf(rs.getString(2)), rs.getInt(3));
                    return null;
                }).list();
        Map<Long, Area> areas = areas();
        Map<Long, Integer> ngCounts = ngCodes.counts();
        return operations.stream()
                .map(o -> view(o, areas.get(o.getAreaId()), counts.getOrDefault(o.getId(), Map.of()), List.of(),
                        List.of(), ngCounts.getOrDefault(o.getId(), 0), List.of()))
                .toList();
    }

    /** 全部（含参数），导出用。 */
    @Transactional(readOnly = true)
    List<OperationView> listWithParams() {
        Map<Long, List<OperationParam>> byOperation = params.selectList(Wrappers.<OperationParam>lambdaQuery()
                        .orderByAsc(OperationParam::getSortOrder))
                .stream().collect(Collectors.groupingBy(OperationParam::getOperationId));
        Map<Long, Area> areas = areas();
        return mapper.selectList(Wrappers.<Operation>lambdaQuery()
                        .orderByAsc(Operation::getSortOrder).orderByAsc(Operation::getCode))
                .stream().map(o -> {
                    List<OperationParam> list = byOperation.getOrDefault(o.getId(), List.of());
                    return view(o, areas.get(o.getAreaId()), counts(list), list, List.of(), 0, List.of());
                }).toList();
    }

    @Transactional(readOnly = true)
    List<OperationOption> options() {
        return mapper.selectList(Wrappers.<Operation>lambdaQuery().eq(Operation::getStatus, DataStatus.ACTIVE)
                        .orderByAsc(Operation::getSortOrder).orderByAsc(Operation::getCode))
                .stream().map(o -> new OperationOption(o.getId(), o.getCode(), strings(o.getNames()), o.getPolarity()))
                .toList();
    }

    @Transactional(readOnly = true)
    OperationView get(long id) {
        return fullView(load(id));
    }

    @Transactional
    OperationView create(CreateOperation request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("masterdata.operation.codeDuplicated", request.code());
        }
        Operation operation = new Operation();
        operation.setCode(request.code());
        operation.setStatus(DataStatus.initial(request.activate()));
        operation.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        apply(operation, request.names(), request.areaId(), request.polarity(), request.reportPoint(),
                request.codingPoint(), request.remark(), request.ext());
        completeness(operation).requireIfNotDraft(operation.getStatus());
        checkArea(operation, operation.getStatus());
        List<ParamInput> inputs = request.params() == null ? List.of() : request.params();
        checkParams(inputs, Map.of(), operation.getStatus());
        try {
            mapper.insert(operation);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.operation.codeDuplicated", request.code());
        }
        saveParams(operation.getId(), inputs, Map.of());
        ngCodes.save(operation.getId(), request.ngCodes(), operation.getStatus());
        OperationView created = fullView(mapper.selectById(operation.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    OperationView update(long id, UpdateOperation request) {
        Operation operation = load(id);
        if (!operation.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        OperationView before = fullView(operation);
        if (!operation.getCode().equals(request.code())) {
            operation.getStatus().checkCodeChangeable();
            if (existsByCode(request.code())) {
                throw BusinessException.conflict("masterdata.operation.codeDuplicated", request.code());
            }
            operation.setCode(request.code());
        }
        operation.setSortOrder(request.sortOrder());
        apply(operation, request.names(), request.areaId(), request.polarity(), request.reportPoint(),
                request.codingPoint(), request.remark(), request.ext());
        completeness(operation).requireIfNotDraft(operation.getStatus());
        checkArea(operation, operation.getStatus());
        Map<Long, OperationParam> existing = currentParams(id);
        List<ParamInput> inputs = request.params() == null ? List.of() : request.params();
        checkParams(inputs, existing, operation.getStatus());
        try {
            if (mapper.updateById(operation) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.operation.codeDuplicated", request.code());
        }
        saveParams(id, inputs, existing);
        ngCodes.save(id, request.ngCodes(), operation.getStatus());
        OperationView after = fullView(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Operation operation = load(id);
        operation.getStatus().checkDeletable();
        if (!stations(id).isEmpty() || usedByRoute(id, false)) {
            throw BusinessException.conflict("masterdata.operation.inUse", operation.getCode());
        }
        boolean usedByBom = jdbc.sql("""
                        select exists (select 1 from masterdata.bom_item i join masterdata.bom b on b.id = i.bom_id
                                       where i.operation_id = :id and not b.deleted)""")
                .param("id", id).query(Boolean.class).single();
        if (usedByBom) {
            throw BusinessException.conflict("masterdata.operation.usedByBom", operation.getCode());
        }
        boolean usedByProcess = jdbc.sql("""
                        select exists (select 1 from masterdata.recipe where operation_id = :id and not deleted)
                            or exists (select 1 from masterdata.equipment_model_operation mo join masterdata.equipment_model m
                                       on m.id = mo.model_id where mo.operation_id = :id and not m.deleted)
                            or exists (select 1 from masterdata.process_standard_item i
                                       join masterdata.operation_param p on p.id = i.param_id
                                       where p.operation_id = :id)
                            or exists (select 1 from masterdata.process_standard_special x
                                       join masterdata.operation_param p on p.id = x.param_id
                                       where p.operation_id = :id)""")
                .param("id", id).query(Boolean.class).single();
        if (usedByProcess) {
            throw BusinessException.conflict("masterdata.operation.usedByProcess", operation.getCode());
        }
        OperationView before = fullView(operation);
        params.delete(Wrappers.<OperationParam>lambdaQuery().eq(OperationParam::getOperationId, id));
        ngCodes.removeAll(id);
        mapper.deleteById(operation);
        audit.record(ENTITY, id, AuditLog.DELETE, operation.getCode(), Map.of("before", before));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Operation> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(o -> batch.add(o.getCode(), completeness(o)));
        batch.orThrow();
        for (Operation operation : targets) {
            if (operation.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            checkArea(operation, DataStatus.ACTIVE);
            changeStatus(operation, DataStatus.ACTIVE);
        }
    }

    /** 批量停用：还有启用的工位在做的工序不能停用。 */
    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Operation operation = load(id);
            if (operation.getStatus() == DataStatus.INACTIVE) {
                continue;
            }
            DataStatus next = operation.getStatus().deactivate();
            if (stations(id).stream().anyMatch(s -> s.status() == DataStatus.ACTIVE)) {
                throw BusinessException.conflict("masterdata.operation.usedByActiveStation", operation.getCode());
            }
            if (usedByRoute(id, true)) {
                throw BusinessException.conflict("masterdata.operation.usedByActiveRoute", operation.getCode());
            }
            changeStatus(operation, next);
        }
    }

    /**
     * Excel 导入工序：按编码新增或更新。导入不改参数；名称写到当前语言下，其他语言的名称保留。
     * 新工序按导入时的选择保存为草稿或直接启用，已有工序的状态不变。
     */
    @Transactional
    ImportResult upsert(List<ImportedOperation> rows, boolean activate, String locale) {
        Map<String, Operation> existing = byCodes(rows.stream().map(ImportedOperation::code).toList());
        int created = 0;
        int updated = 0;
        Completeness.Batch batch = Completeness.batch();
        List<Operation> operations = new ArrayList<>();
        for (ImportedOperation row : rows) {
            Operation operation = existing.get(row.code());
            Map<String, String> names = new LinkedHashMap<>();
            if (operation == null) {
                operation = new Operation();
                operation.setCode(row.code());
                operation.setStatus(DataStatus.initial(activate));
                operation.setSortOrder(row.sortOrder() == null ? 0 : row.sortOrder());
                operation.setRemark(null);
            } else {
                names.putAll(strings(operation.getNames()));
                if (row.sortOrder() != null) {
                    operation.setSortOrder(row.sortOrder());
                }
            }
            names.put(locale, row.name());
            apply(operation, names, row.areaId(), row.polarity(), row.reportPoint(), row.codingPoint(),
                    row.remark() == null ? operation.getRemark() : row.remark(),
                    operation.getId() == null ? null : operation.getExt());
            if (operation.getStatus() != DataStatus.DRAFT) {
                batch.add(operation.getCode(), completeness(operation));
            }
            checkArea(operation, operation.getStatus());
            operations.add(operation);
        }
        batch.orThrow();
        for (Operation operation : operations) {
            if (operation.getId() == null) {
                mapper.insert(operation);
                created++;
            } else if (mapper.updateById(operation) == 0) {
                throw BusinessException.staleVersion();
            } else {
                updated++;
            }
        }
        audit.record(ENTITY, null, AuditLog.IMPORT, created + "/" + updated, Map.of("created", created, "updated", updated));
        return new ImportResult(created, updated, List.of());
    }

    /**
     * Excel 导入参数：按"工序编码 + 参数编码"新增或更新，不删除文件里没有的参数。名称写到当前语言下。
     * 规则和在页面上保存工序一样（同一工序里编码唯一、启用过的工序不能改已有参数的类型和数据类型……）。
     */
    @Transactional
    ImportResult upsertParams(Map<String, List<ParamInput>> rowsByOperation, String locale) {
        Map<String, Operation> operations = byCodes(List.copyOf(rowsByOperation.keySet()));
        int created = 0;
        int updated = 0;
        for (Map.Entry<String, List<ParamInput>> entry : rowsByOperation.entrySet()) {
            Operation operation = operations.get(entry.getKey());
            if (operation == null) {
                throw new BusinessException("masterdata.operation.import.badOperation", entry.getKey());
            }
            Map<Long, OperationParam> existing = currentParams(operation.getId());
            Map<String, OperationParam> existingByCode = existing.values().stream()
                    .collect(Collectors.toMap(OperationParam::getCode, p -> p));
            // 文件里有的参数按编码替换，没有的保留原样
            Map<String, ParamInput> merged = new LinkedHashMap<>();
            existing.values().stream().sorted((a, b) -> Integer.compare(a.getSortOrder(), b.getSortOrder()))
                    .forEach(p -> merged.put(p.getCode(), input(p)));
            for (ParamInput row : entry.getValue()) {
                OperationParam old = existingByCode.get(row.code());
                Map<String, String> names = new LinkedHashMap<>(old == null ? Map.of() : strings(old.getNames()));
                names.putAll(row.names());
                if (old == null) {
                    created++;
                } else {
                    updated++;
                }
                merged.put(row.code(), new ParamInput(old == null ? null : old.getId(), row.paramType(), row.code(),
                        names, row.dataType(), row.unit(), row.decimals(), row.required(), row.judge(), row.spc(),
                        row.source(), row.collectMode(), row.settingCode(), row.special(), row.remark()));
            }
            List<ParamInput> inputs = List.copyOf(merged.values());
            checkParams(inputs, existing, operation.getStatus());
            saveParams(operation.getId(), inputs, existing);
            // 参数改了也算工序改了：版本号加一，别人手里的旧页面保存时会提示刷新
            if (mapper.updateById(operation) == 0) {
                throw BusinessException.staleVersion();
            }
        }
        audit.record(ENTITY, null, AuditLog.IMPORT, "params " + created + "/" + updated,
                Map.of("created", created, "updated", updated, "locale", locale));
        return new ImportResult(created, updated, List.of());
    }

    /** 全部工序编码，导入参数时检查工序存不存在。 */
    @Transactional(readOnly = true)
    Set<String> codes() {
        return mapper.selectList(Wrappers.<Operation>lambdaQuery().select(Operation::getCode))
                .stream().map(Operation::getCode).collect(Collectors.toSet());
    }

    /** 工序表单选工段用。 */
    @Transactional(readOnly = true)
    List<OperationDtos.AreaOption> areaOptions() {
        return areas().values().stream()
                .sorted((a, b) -> a.code().compareTo(b.code()))
                .map(a -> new OperationDtos.AreaOption(a.id(), a.code(), a.name(), a.status())).toList();
    }

    /** 工段编码 → ID，导入用。 */
    @Transactional(readOnly = true)
    Map<String, Long> areaIdsByCode() {
        Map<String, Long> result = new HashMap<>();
        areas().values().forEach(a -> result.put(a.code(), a.id()));
        return result;
    }

    /** 启用前必填的字段：名称。 */
    static Completeness completeness(Operation o) {
        return Completeness.check().require("names", "masterdata.operation.field.names", o.getNames());
    }

    /** 导入时一行工序。 */
    record ImportedOperation(String code, String name, Long areaId, Polarity polarity, boolean reportPoint,
                             boolean codingPoint, Integer sortOrder, String remark) {
    }

    // ---------- 参数 ----------

    /**
     * 参数的校验：编码不重复、都有名称、单位是能用的字典值、对应的设定参数存在；
     * 启用过的工序，已有参数的编码、类型、数据类型不能改。
     */
    private void checkParams(List<ParamInput> inputs, Map<Long, OperationParam> existing, DataStatus status) {
        Set<String> codes = new HashSet<>();
        Set<String> settingCodes = inputs.stream().filter(p -> p.paramType() == ParamType.SETTING)
                .map(ParamInput::code).collect(Collectors.toSet());
        for (ParamInput p : inputs) {
            if (!codes.add(p.code())) {
                throw new BusinessException("masterdata.operation.paramCodeDuplicated", p.code());
            }
            if (p.names().values().stream().noneMatch(StringUtils::hasText)) {
                throw new BusinessException("masterdata.operation.paramNameRequired", p.code());
            }
            String unit = blankToNull(p.unit());
            if (p.dataType() == ParamDataType.NUMBER && unit != null) {
                OperationParam old = p.id() == null ? null : existing.get(p.id());
                // 已经在用的单位（后来被停用了）可以继续用，新选的必须是启用的
                boolean unchanged = old != null && unit.equals(old.getUnit());
                if (!unchanged && !dictionaries.isReferenceable(OperationPermissions.UNIT, unit)) {
                    throw new BusinessException("masterdata.operation.paramUnitInvalid", p.code(), unit);
                }
            }
            String setting = blankToNull(p.settingCode());
            if (p.paramType() == ParamType.PROCESS && setting != null && !settingCodes.contains(setting)) {
                throw new BusinessException("masterdata.operation.paramSettingNotFound", p.code(), setting);
            }
            if (p.id() == null) {
                continue;
            }
            OperationParam old = existing.get(p.id());
            if (old == null) {
                throw BusinessException.notFound("masterdata.operation.paramNotFound", p.id());
            }
            boolean identityChanged = !old.getCode().equals(p.code()) || old.getParamType() != p.paramType()
                    || old.getDataType() != p.dataType();
            if (identityChanged && status != DataStatus.DRAFT) {
                throw new BusinessException("masterdata.operation.paramLocked", old.getCode());
            }
        }
    }

    /** 按请求保存参数：带 ID 的更新，不带的新增，请求里没有的删除。同一类参数按请求里的先后排序。 */
    private void saveParams(long operationId, List<ParamInput> inputs, Map<Long, OperationParam> existing) {
        Set<Long> kept = inputs.stream().map(ParamInput::id).filter(Objects::nonNull).collect(Collectors.toSet());
        List<Long> removed = existing.keySet().stream().filter(id -> !kept.contains(id)).toList();
        if (!removed.isEmpty()) {
            // 被工艺标准、配方用到的参数不能删（各版本都算，停用的也算：要还原当时的标准）
            List<String> used = jdbc.sql("""
                            select p.code from masterdata.operation_param p where p.id in (:ids) and (
                                exists (select 1 from masterdata.process_standard_item i where i.param_id = p.id)
                                or exists (select 1 from masterdata.process_standard_special x where x.param_id = p.id)
                                or exists (select 1 from masterdata.recipe_param r where r.param_id = p.id))
                            order by p.code""")
                    .param("ids", removed).query(String.class).list();
            if (!used.isEmpty()) {
                throw BusinessException.conflict("masterdata.operation.paramInUse", String.join("、", used));
            }
            params.deleteByIds(removed);
        }
        // 先把要改编码的参数挪开，避免和同一批里新用这个编码的参数撞上唯一索引
        for (ParamInput p : inputs) {
            OperationParam old = p.id() == null ? null : existing.get(p.id());
            if (old != null && !old.getCode().equals(p.code())) {
                old.setCode("~" + old.getId());
                params.updateById(old);
            }
        }
        Map<ParamType, Integer> order = new EnumMap<>(ParamType.class);
        for (ParamInput p : inputs) {
            OperationParam param = p.id() == null ? new OperationParam() : existing.get(p.id());
            param.setOperationId(operationId);
            param.setParamType(p.paramType());
            param.setCode(p.code());
            Map<String, Object> names = new LinkedHashMap<>();
            p.names().forEach((tag, name) -> {
                if (StringUtils.hasText(name)) {
                    names.put(tag, name.strip());
                }
            });
            param.setNames(names);
            param.setDataType(p.dataType());
            boolean number = p.dataType() == ParamDataType.NUMBER;
            param.setUnit(number ? blankToNull(p.unit()) : null);
            param.setDecimals(number ? p.decimals() : null);
            // 必采：设备设定是下发的设定值，不是采集来的，没有必采
            param.setRequired(p.paramType() != ParamType.SETTING && Boolean.TRUE.equals(p.required()));
            // 产品特性、过程特性：采集方式（产品特性默认按产品，过程特性默认按时间采样）、数据来源、特殊特性；
            // 判定、SPC 只有按产品采集的产品特性有；对应的设定参数只有过程特性有
            boolean characteristic = p.paramType() != ParamType.SETTING;
            CollectMode mode = !characteristic ? null : p.collectMode() != null ? p.collectMode()
                    : p.paramType() == ParamType.PRODUCT ? CollectMode.PER_UNIT : CollectMode.SAMPLED;
            boolean judgeable = p.paramType() == ParamType.PRODUCT && mode == CollectMode.PER_UNIT;
            param.setCollectMode(mode);
            param.setJudge(judgeable && Boolean.TRUE.equals(p.judge()));
            param.setSpc(judgeable && Boolean.TRUE.equals(p.spc()));
            param.setSource(characteristic ? (p.source() == null ? ParamSource.EQUIPMENT : p.source()) : null);
            param.setSettingCode(p.paramType() == ParamType.PROCESS ? blankToNull(p.settingCode()) : null);
            param.setSpecial(characteristic && Boolean.TRUE.equals(p.special()));
            param.setSortOrder(order.merge(p.paramType(), 10, Integer::sum));
            param.setRemark(blankToNull(p.remark()));
            if (param.getId() == null) {
                params.insert(param);
            } else {
                params.updateById(param);
            }
        }
    }

    private Map<Long, OperationParam> currentParams(long operationId) {
        Map<Long, OperationParam> result = new LinkedHashMap<>();
        params.selectList(Wrappers.<OperationParam>lambdaQuery().eq(OperationParam::getOperationId, operationId)
                        .orderByAsc(OperationParam::getSortOrder))
                .forEach(p -> result.put(p.getId(), p));
        return result;
    }

    private static ParamInput input(OperationParam p) {
        return new ParamInput(p.getId(), p.getParamType(), p.getCode(), strings(p.getNames()), p.getDataType(),
                p.getUnit(), p.getDecimals(), p.getRequired(), p.getJudge(), p.getSpc(), p.getSource(),
                p.getCollectMode(), p.getSettingCode(), p.getSpecial(), p.getRemark());
    }

    // ---------- 工段、工位 ----------

    private record Area(long id, String code, String name, DataStatus status) {
    }

    private Map<Long, Area> areas() {
        Map<Long, Area> result = new HashMap<>();
        jdbc.sql("select id, code, name, status from masterdata.plant_unit where kind = 'AREA' and not deleted")
                .query((rs, i) -> new Area(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(a -> result.put(a.id(), a));
        return result;
    }

    /** 工段必须是工厂结构里的工段；启用的工序只能挂启用的工段。 */
    private void checkArea(Operation operation, DataStatus status) {
        if (operation.getAreaId() == null) {
            return;
        }
        Area area = areas().get(operation.getAreaId());
        if (area == null) {
            throw new BusinessException("masterdata.operation.areaNotFound", operation.getAreaId());
        }
        if (status == DataStatus.ACTIVE && area.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.operation.areaNotActive", area.code());
        }
    }

    private List<StationRef> stations(long operationId) {
        return jdbc.sql("""
                        select s.id, s.code, s.name, l.code, l.name, s.status
                        from masterdata.plant_unit s left join masterdata.plant_unit l on l.id = s.parent_id
                        where s.kind = 'STATION' and not s.deleted and s.operation_id = :id
                        order by l.code, s.sort_order, s.code""")
                .param("id", operationId)
                .query((rs, i) -> new StationRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), DataStatus.valueOf(rs.getString(6))))
                .list();
    }

    /** 有没有工艺流程用到这道工序；onlyActive 为真时只看启用的流程。 */
    private boolean usedByRoute(long operationId, boolean onlyActive) {
        return jdbc.sql("""
                        select exists (select 1 from masterdata.route_step s join masterdata.route r on r.id = s.route_id
                                       where s.operation_id = :id and not r.deleted"""
                        + (onlyActive ? " and r.status = 'ACTIVE'" : "") + ")")
                .param("id", operationId).query(Boolean.class).single();
    }

    // ---------- 内部 ----------

    private void changeStatus(Operation operation, DataStatus next) {
        DataStatus before = operation.getStatus();
        operation.setStatus(next);
        if (mapper.updateById(operation) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, operation.getId(), AuditLog.UPDATE, operation.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private Map<String, Operation> byCodes(List<String> codes) {
        Map<String, Operation> result = new HashMap<>();
        for (int from = 0; from < codes.size(); from += 1000) {
            List<String> chunk = codes.subList(from, Math.min(from + 1000, codes.size()));
            mapper.selectList(Wrappers.<Operation>lambdaQuery().in(Operation::getCode, chunk))
                    .forEach(o -> result.put(o.getCode(), o));
        }
        return result;
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Operation>lambdaQuery().eq(Operation::getCode, code));
    }

    private Operation load(long id) {
        Operation operation = mapper.selectById(id);
        if (operation == null) {
            throw BusinessException.notFound("masterdata.operation.notFound", id);
        }
        return operation;
    }

    private static void apply(Operation operation, Map<String, String> names, Long areaId, Polarity polarity,
                              Boolean reportPoint, Boolean codingPoint, String remark, Map<String, Object> ext) {
        Map<String, Object> clean = new LinkedHashMap<>();
        names.forEach((tag, name) -> {
            if (StringUtils.hasText(name)) {
                clean.put(tag, name.strip());
            }
        });
        operation.setNames(clean);
        operation.setAreaId(areaId);
        operation.setPolarity(polarity == null ? Polarity.NONE : polarity);
        operation.setReportPoint(Boolean.TRUE.equals(reportPoint));
        operation.setCodingPoint(Boolean.TRUE.equals(codingPoint));
        operation.setRemark(blankToNull(remark));
        operation.setExt(ext == null ? Map.of() : ext);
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

    private static Map<ParamType, Integer> counts(List<OperationParam> list) {
        Map<ParamType, Integer> result = new EnumMap<>(ParamType.class);
        list.forEach(p -> result.merge(p.getParamType(), 1, Integer::sum));
        return result;
    }

    private OperationView fullView(Operation o) {
        List<OperationParam> list = List.copyOf(currentParams(o.getId()).values());
        List<OperationDtos.NgView> ngs = ngCodes.of(o.getId());
        return view(o, o.getAreaId() == null ? null : areas().get(o.getAreaId()), counts(list), list, stations(o.getId()),
                ngs.size(), ngs);
    }

    private static OperationView view(Operation o, Area area, Map<ParamType, Integer> counts,
                                      List<OperationParam> list, List<StationRef> stations, int ngCount,
                                      List<OperationDtos.NgView> ngs) {
        List<ParamView> paramViews = list.stream()
                .map(p -> new ParamView(p.getId(), p.getParamType(), p.getCode(), strings(p.getNames()),
                        p.getDataType(), p.getUnit(), p.getDecimals(), p.getRequired(), p.getJudge(), p.getSpc(),
                        p.getSource(), p.getCollectMode(), p.getSettingCode(), Boolean.TRUE.equals(p.getSpecial()),
                        p.getSortOrder(), p.getRemark()))
                .toList();
        return new OperationView(o.getId(), o.getCode(), strings(o.getNames()), o.getAreaId(),
                area == null ? null : area.code(), area == null ? null : area.name(), o.getPolarity(),
                o.getReportPoint(), o.getCodingPoint(), o.getSortOrder(), counts, paramViews, stations, ngCount, ngs,
                o.getStatus(), completeness(o).missingFields(), o.getRemark(), o.getExt(), o.getVersion(),
                o.getUpdatedBy(), o.getUpdatedAt());
    }
}
