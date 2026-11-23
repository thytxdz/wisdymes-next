package com.wisdytech.mes.masterdata.equipment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.AssetLogView;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.BatchField;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.BatchUpdateEquipment;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.ChangeAssetStatus;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.CreateEquipment;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.EquipmentFormOptions;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.EquipmentView;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.ModelOption;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.PlaceOption;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.StationRef;
import com.wisdytech.mes.masterdata.equipment.EquipmentDtos.UpdateEquipment;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 设备台账的业务规则（2026-11-21 决策，第 1 批）：
 * <ul>
 *   <li>厂家、设备类别、能做的工序、告警代码都跟着设备型号；</li>
 *   <li>位置：生产设备挂在工位上（多对多），只能挂"型号能做的工序"对应的工位，产线、车间、工序从工位推出来；
 *   非生产设备（或者还没上线的设备）填所在车间、环境区；</li>
 *   <li>资产状态：安装调试 → 在用 ⇄ 闲置 → 报废 → 已处置；现在手动改，每次改动记一条记录；
 *   报废、已处置的设备不能挂工位；</li>
 *   <li>新选的型号、工位、车间、环境区、责任人、部门要是启用的（已经选了的后来停用了不受影响）；</li>
 *   <li>启用前必填：名称、型号；启用时型号要是启用的。只有草稿能删除。</li>
 * </ul>
 */
@Service
class EquipmentService {

    static final String ENTITY = "masterdata.equipment";
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final EquipmentMapper mapper;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Dictionaries dictionaries;

    EquipmentService(EquipmentMapper mapper, AuditLog audit, JdbcClient jdbc, JsonMapper json,
                     Dictionaries dictionaries) {
        this.mapper = mapper;
        this.audit = audit;
        this.jdbc = jdbc;
        this.json = json;
        this.dictionaries = dictionaries;
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<EquipmentView> list() {
        Refs refs = refs();
        Map<Long, List<Long>> stations = stationsOf(null);
        return mapper.selectList(Wrappers.<Equipment>lambdaQuery().orderByAsc(Equipment::getCode)).stream()
                .map(x -> view(x, stations.getOrDefault(x.getId(), List.of()), refs)).toList();
    }

    @Transactional(readOnly = true)
    EquipmentView get(long id) {
        return view(load(id), stationsOf(id).getOrDefault(id, List.of()), refs());
    }

    @Transactional(readOnly = true)
    EquipmentFormOptions formOptions() {
        Refs refs = refs();
        return new EquipmentFormOptions(List.copyOf(refs.models().values()), List.copyOf(refs.stations().values()),
                List.copyOf(refs.workshops().values()), List.copyOf(refs.envZones().values()),
                List.copyOf(refs.users().values()), List.copyOf(refs.departments().values()));
    }

    @Transactional(readOnly = true)
    List<AssetLogView> assetLogs(long id) {
        load(id);
        return jdbc.sql("""
                        select from_status, to_status, changed_on, remark, changed_by, changed_at
                        from masterdata.equipment_asset_log where equipment_id = :id order by changed_at desc, id desc""")
                .param("id", id)
                .query((rs, i) -> new AssetLogView(rs.getString(1) == null ? null : AssetStatus.valueOf(rs.getString(1)),
                        AssetStatus.valueOf(rs.getString(2)), rs.getObject(3, LocalDate.class), rs.getString(4),
                        rs.getString(5), rs.getObject(6, OffsetDateTime.class)))
                .list();
    }

    // ---------- 保存 ----------

    @Transactional
    EquipmentView create(CreateEquipment r) {
        if (existsByCode(r.code())) {
            throw BusinessException.conflict("masterdata.equipment.codeDuplicated", r.code());
        }
        Equipment x = new Equipment();
        x.setCode(r.code().strip());
        x.setStatus(DataStatus.initial(r.activate()));
        x.setAssetStatus(r.assetStatus() == null ? AssetStatus.COMMISSIONING : r.assetStatus());
        Refs refs = refs();
        Fields f = new Fields(r.name(), r.modelId(), r.grade(), r.assetNo(), r.serialNo(), r.manufactureDate(),
                r.arrivalDate(), r.acceptanceDate(), r.workshopId(), r.envZoneId(), r.responsibleUserId(),
                r.departmentId(), r.remark(), r.ext());
        apply(x, f, refs);
        List<Long> stations = stations(x, r.stationIds(), List.of(), refs);
        completeness(x).requireIfNotDraft(x.getStatus());
        if (x.getStatus() == DataStatus.ACTIVE) {
            checkModelActive(x, refs);
        }
        try {
            mapper.insert(x);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.equipment.codeDuplicated", r.code());
        }
        saveStations(x.getId(), stations);
        log(x.getId(), null, x.getAssetStatus(), LocalDate.now(), null);
        EquipmentView created = get(x.getId());
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    EquipmentView update(long id, UpdateEquipment r) {
        Equipment x = load(id);
        if (!x.getVersion().equals(r.version())) {
            throw BusinessException.staleVersion();
        }
        EquipmentView before = get(id);
        String code = r.code().strip();
        if (!x.getCode().equals(code)) {
            x.getStatus().checkCodeChangeable();
            if (existsByCode(code)) {
                throw BusinessException.conflict("masterdata.equipment.codeDuplicated", code);
            }
            x.setCode(code);
        }
        Refs refs = refs();
        Fields f = new Fields(r.name(), r.modelId(), r.grade(), r.assetNo(), r.serialNo(), r.manufactureDate(),
                r.arrivalDate(), r.acceptanceDate(), r.workshopId(), r.envZoneId(), r.responsibleUserId(),
                r.departmentId(), r.remark(), r.ext());
        apply(x, f, refs);
        List<Long> stations = stations(x, r.stationIds(), before.stations().stream().map(StationRef::id).toList(),
                refs);
        completeness(x).requireIfNotDraft(x.getStatus());
        if (x.getStatus() == DataStatus.ACTIVE) {
            checkModelActive(x, refs);
        }
        try {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.equipment.codeDuplicated", code);
        }
        jdbc.sql("delete from masterdata.equipment_station where equipment_id = :id").param("id", id).update();
        saveStations(id, stations);
        EquipmentView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    /** 手动改资产状态：报废、已处置的设备要先从工位上卸下来。 */
    @Transactional
    EquipmentView changeAssetStatus(long id, ChangeAssetStatus r) {
        Equipment x = load(id);
        AssetStatus from = x.getAssetStatus();
        if (from == r.assetStatus()) {
            return get(id);
        }
        if (!r.assetStatus().mountable() && !stationsOf(id).getOrDefault(id, List.of()).isEmpty()) {
            throw BusinessException.conflict("masterdata.equipment.unmountFirst", x.getCode());
        }
        x.setAssetStatus(r.assetStatus());
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        log(id, from, r.assetStatus(), r.changedOn() == null ? LocalDate.now() : r.changedOn(), text(r.remark()));
        audit.record(ENTITY, id, AuditLog.UPDATE, x.getCode(),
                Map.of("before", Map.of("assetStatus", from), "after", Map.of("assetStatus", r.assetStatus())));
        return get(id);
    }

    @Transactional
    void delete(long id) {
        Equipment x = load(id);
        x.getStatus().checkDeletable();
        EquipmentView before = get(id);
        jdbc.sql("delete from masterdata.equipment_station where equipment_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.equipment_asset_log where equipment_id = :id").param("id", id).update();
        mapper.deleteById(x);
        audit.record(ENTITY, id, AuditLog.DELETE, x.getCode(), Map.of("before", before));
    }

    /** 批量启用：有一条没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Equipment> targets = ids.stream().distinct().map(this::load).toList();
        Completeness.Batch batch = Completeness.batch();
        targets.forEach(x -> batch.add(x.getCode(), completeness(x)));
        batch.orThrow();
        Refs refs = refs();
        for (Equipment x : targets) {
            if (x.getStatus() != DataStatus.ACTIVE) {
                checkModelActive(x, refs);
                changeStatus(x, DataStatus.ACTIVE);
            }
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        for (Long id : ids.stream().distinct().toList()) {
            Equipment x = load(id);
            if (x.getStatus() != DataStatus.INACTIVE) {
                changeStatus(x, x.getStatus().deactivate());
            }
        }
    }

    // ---------- 批量修改 ----------

    /** 批量修改：只改选中的字段；有一台不满足规则就整批不改。 */
    @Transactional
    void batchUpdate(BatchUpdateEquipment r) {
        Refs refs = refs();
        Map<Long, List<Long>> mounted = stationsOf(null);
        Set<BatchField> fields = r.fields();
        List<Equipment> targets = r.ids().stream().distinct().map(this::load).toList();
        Map<Long, EquipmentView> before = new HashMap<>();
        Completeness.Batch batch = Completeness.batch();
        for (Equipment x : targets) {
            List<Long> stations = mounted.getOrDefault(x.getId(), List.of());
            before.put(x.getId(), view(x, stations, refs));
            Fields f = current(x);
            f = new Fields(f.name(), fields.contains(BatchField.MODEL) ? r.modelId() : f.modelId(),
                    fields.contains(BatchField.GRADE) ? r.grade() : f.grade(), f.assetNo(), f.serialNo(),
                    f.manufactureDate(), f.arrivalDate(), f.acceptanceDate(),
                    fields.contains(BatchField.WORKSHOP) ? r.workshopId() : f.workshopId(),
                    fields.contains(BatchField.ENV_ZONE) ? r.envZoneId() : f.envZoneId(),
                    fields.contains(BatchField.RESPONSIBLE_USER) ? r.responsibleUserId() : f.responsibleUserId(),
                    fields.contains(BatchField.DEPARTMENT) ? r.departmentId() : f.departmentId(),
                    f.remark(), f.ext());
            apply(x, f, refs);
            // 换了型号：已经挂着的工位要还是新型号能做的工序
            stations(x, stations, stations, refs);
            if (x.getStatus() != DataStatus.DRAFT) {
                batch.add(x.getCode(), completeness(x));
            }
        }
        batch.orThrow();
        for (Equipment x : targets) {
            if (x.getStatus() == DataStatus.ACTIVE) {
                checkModelActive(x, refs);
            }
        }
        for (Equipment x : targets) {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
            EquipmentView after = get(x.getId());
            audit.record(ENTITY, x.getId(), AuditLog.UPDATE, x.getCode(),
                    Map.of("before", before.get(x.getId()), "after", after));
        }
    }

    // ---------- 导入 ----------

    /**
     * 导入的一行。引用填的是编码（责任人填账号），空着（null）的意思是：新设备不填，<b>已有设备不改</b>。
     * 这样可以先只导入编码和名称建好台账，以后再导入或批量修改其他信息，不会把已经维护好的内容清空。
     *
     * @param assetStatus 只对新设备有效（初始资产状态，不填 = 安装调试）；已有设备填了别的状态会报错，资产状态要在页面上改
     * @param stations    工位编码；填了就整体替换原来挂的工位
     */
    record ImportRow(int rowNumber, String code, String name, String model, String grade, AssetStatus assetStatus,
                     String assetNo, String serialNo, LocalDate manufactureDate, LocalDate arrivalDate,
                     LocalDate acceptanceDate, List<String> stations, String workshop, String envZone,
                     String responsible, String department, String remark) {
    }

    /**
     * 导入时某一行的错误。
     *
     * @param field 出错的列（翻译键），没有对应的列时为空
     */
    record RowError(int rowNumber, String field, String code, Object[] args) {
    }

    record ImportOutcome(int created, int updated, List<RowError> errors) {
    }

    /**
     * 按设备编码导入：编码已存在就更新，不存在就新增。先检查全部行，有任何错误就整批不导入。
     *
     * @param activate 新设备导入后直接启用（启用前必填的名称、型号要有）；不勾选就是草稿
     * @param write    为假时只检查不写入（文件里已经有格式错误时，也把业务规则的错误一起告诉用户）
     */
    @Transactional
    ImportOutcome importRows(List<ImportRow> rows, boolean activate, boolean write) {
        Refs refs = refs();
        Map<String, Long> models = new HashMap<>();
        refs.models().values().forEach(m -> models.put(m.code(), m.id()));
        Map<String, Long> stationIds = new HashMap<>();
        refs.stations().values().forEach(s -> stationIds.put(s.code(), s.id()));
        Map<String, Long> workshops = codes(refs.workshops());
        Map<String, Long> envZones = codes(refs.envZones());
        Map<String, Long> users = codes(refs.users());
        Map<String, Long> departments = codes(refs.departments());
        Map<String, Equipment> existing = new HashMap<>();
        List<String> codes = rows.stream().map(ImportRow::code).toList();
        for (int from = 0; from < codes.size(); from += 1000) {
            mapper.selectList(Wrappers.<Equipment>lambdaQuery()
                            .in(Equipment::getCode, codes.subList(from, Math.min(from + 1000, codes.size()))))
                    .forEach(x -> existing.put(x.getCode(), x));
        }
        Map<Long, List<Long>> mounted = stationsOf(null);

        List<RowError> errors = new ArrayList<>();
        List<Equipment> targets = new ArrayList<>();
        List<List<Long>> targetStations = new ArrayList<>();
        for (ImportRow row : rows) {
            int before = errors.size();
            Long modelId = resolve(row, "model", row.model(), models, "masterdata.equipment.import.badModel", errors);
            Long workshopId = resolve(row, "workshop", row.workshop(), workshops,
                    "masterdata.equipment.import.badWorkshop", errors);
            Long envZoneId = resolve(row, "envZone", row.envZone(), envZones,
                    "masterdata.equipment.import.badEnvZone", errors);
            Long userId = resolve(row, "responsible", row.responsible(), users,
                    "masterdata.equipment.import.badUser", errors);
            Long departmentId = resolve(row, "department", row.department(), departments,
                    "masterdata.equipment.import.badDepartment", errors);
            List<Long> stations = null;
            if (row.stations() != null) {
                stations = new ArrayList<>();
                for (String code : row.stations()) {
                    Long id = stationIds.get(code);
                    if (id == null) {
                        errors.add(new RowError(row.rowNumber(), "stations", "masterdata.equipment.import.badStation",
                                new Object[] {code}));
                    } else {
                        stations.add(id);
                    }
                }
            }
            if (errors.size() > before) {
                continue;
            }
            Equipment x = existing.get(row.code());
            boolean isNew = x == null;
            List<Long> beforeStations = isNew ? List.of() : mounted.getOrDefault(x.getId(), List.of());
            try {
                if (isNew) {
                    x = new Equipment();
                    x.setCode(row.code());
                    x.setStatus(DataStatus.initial(activate));
                    x.setAssetStatus(row.assetStatus() == null ? AssetStatus.COMMISSIONING : row.assetStatus());
                } else if (row.assetStatus() != null && row.assetStatus() != x.getAssetStatus()) {
                    throw new BusinessException("masterdata.equipment.import.assetStatusChanged");
                }
                Fields f = current(x);
                apply(x, new Fields(or(row.name(), f.name()), or(modelId, f.modelId()), or(row.grade(), f.grade()),
                        or(row.assetNo(), f.assetNo()), or(row.serialNo(), f.serialNo()),
                        or(row.manufactureDate(), f.manufactureDate()), or(row.arrivalDate(), f.arrivalDate()),
                        or(row.acceptanceDate(), f.acceptanceDate()), or(workshopId, f.workshopId()),
                        or(envZoneId, f.envZoneId()), or(userId, f.responsibleUserId()),
                        or(departmentId, f.departmentId()), or(row.remark(), f.remark()), f.ext()), refs);
                List<Long> next = stations(x, stations == null ? beforeStations : stations, beforeStations, refs);
                if (x.getStatus() != DataStatus.DRAFT) {
                    completeness(x).missing().forEach(m -> errors.add(new RowError(row.rowNumber(),
                            m.field().equals("modelId") ? "model" : m.field(),
                            "platform.data.requiredToActivate", new Object[0])));
                    if (x.getStatus() == DataStatus.ACTIVE) {
                        checkModelActive(x, refs);
                    }
                }
                targets.add(x);
                targetStations.add(next);
            } catch (BusinessException e) {
                errors.add(new RowError(row.rowNumber(), null, e.getCode(), e.getArgs()));
            }
        }
        if (!errors.isEmpty() || !write) {
            return new ImportOutcome(0, 0, errors);
        }
        int created = 0;
        int updated = 0;
        for (int i = 0; i < targets.size(); i++) {
            Equipment x = targets.get(i);
            if (x.getId() == null) {
                mapper.insert(x);
                log(x.getId(), null, x.getAssetStatus(), LocalDate.now(), null);
                created++;
            } else {
                if (mapper.updateById(x) == 0) {
                    throw BusinessException.staleVersion();
                }
                jdbc.sql("delete from masterdata.equipment_station where equipment_id = :id")
                        .param("id", x.getId()).update();
                updated++;
            }
            saveStations(x.getId(), targetStations.get(i));
        }
        audit.record(ENTITY, null, AuditLog.IMPORT, created + "/" + updated,
                Map.of("created", created, "updated", updated));
        return new ImportOutcome(created, updated, List.of());
    }

    /** 导出用：车间、环境区、责任人、部门的编码（视图里只有名称） */
    @Transactional(readOnly = true)
    Map<Long, String> placeCodes() {
        Refs refs = refs();
        Map<Long, String> result = new HashMap<>();
        for (Map<Long, PlaceOption> places : List.of(refs.workshops(), refs.envZones(), refs.departments())) {
            places.values().forEach(p -> result.put(p.id(), p.code()));
        }
        return result;
    }

    /** 导出用：责任人账号（用户和车间的 ID 可能重复，单独取） */
    @Transactional(readOnly = true)
    Map<Long, String> usernames() {
        Map<Long, String> result = new HashMap<>();
        refs().users().values().forEach(p -> result.put(p.id(), p.code()));
        return result;
    }

    private static Map<String, Long> codes(Map<Long, PlaceOption> places) {
        Map<String, Long> result = new HashMap<>();
        places.values().forEach(p -> result.put(p.code(), p.id()));
        return result;
    }

    private static Long resolve(ImportRow row, String field, String code, Map<String, Long> ids, String error,
                                List<RowError> errors) {
        if (code == null) {
            return null;
        }
        Long id = ids.get(code);
        if (id == null) {
            errors.add(new RowError(row.rowNumber(), field, error, new Object[] {code}));
        }
        return id;
    }

    private static <T> T or(T value, T current) {
        return value != null ? value : current;
    }

    private static Fields current(Equipment x) {
        return new Fields(x.getName(), x.getModelId(), x.getGrade(), x.getAssetNo(), x.getSerialNo(),
                x.getManufactureDate(), x.getArrivalDate(), x.getAcceptanceDate(), x.getWorkshopId(),
                x.getEnvZoneId(), x.getResponsibleUserId(), x.getDepartmentId(), x.getRemark(), x.getExt());
    }

    // ---------- 规则 ----------

    private record Fields(String name, Long modelId, String grade, String assetNo, String serialNo,
                          LocalDate manufactureDate, LocalDate arrivalDate, LocalDate acceptanceDate,
                          Long workshopId, Long envZoneId, Long responsibleUserId, Long departmentId,
                          String remark, Map<String, Object> ext) {
    }

    /** 引用的数据：新选的（和原来不同的）要存在、是启用的 */
    private void apply(Equipment x, Fields f, Refs refs) {
        if (changed(x.getModelId(), f.modelId())) {
            ModelOption m = refs.models().get(f.modelId());
            if (m == null) {
                throw new BusinessException("masterdata.equipment.modelNotFound", String.valueOf(f.modelId()));
            }
            requireActive(m.status(), "masterdata.equipment.modelNotActive", m.code());
        }
        String grade = text(f.grade());
        if (grade != null && !grade.equals(x.getGrade())
                && !dictionaries.isReferenceable(EquipmentPermissions.GRADE, grade)) {
            throw new BusinessException("masterdata.equipment.gradeInvalid", grade);
        }
        checkPlace(x.getWorkshopId(), f.workshopId(), refs.workshops(), "masterdata.equipment.workshopInvalid");
        checkPlace(x.getEnvZoneId(), f.envZoneId(), refs.envZones(), "masterdata.equipment.envZoneInvalid");
        checkPlace(x.getResponsibleUserId(), f.responsibleUserId(), refs.users(), "masterdata.equipment.userInvalid");
        checkPlace(x.getDepartmentId(), f.departmentId(), refs.departments(), "masterdata.equipment.departmentInvalid");
        x.setName(text(f.name()));
        x.setModelId(f.modelId());
        x.setGrade(grade);
        x.setAssetNo(text(f.assetNo()));
        x.setSerialNo(text(f.serialNo()));
        x.setManufactureDate(f.manufactureDate());
        x.setArrivalDate(f.arrivalDate());
        x.setAcceptanceDate(f.acceptanceDate());
        x.setWorkshopId(f.workshopId());
        x.setEnvZoneId(f.envZoneId());
        x.setResponsibleUserId(f.responsibleUserId());
        x.setDepartmentId(f.departmentId());
        x.setRemark(text(f.remark()));
        x.setExt(f.ext() == null ? Map.of() : f.ext());
    }

    private static void checkPlace(Long before, Long after, Map<Long, PlaceOption> options, String code) {
        if (!changed(before, after)) {
            return;
        }
        PlaceOption p = options.get(after);
        if (p == null || p.status() != DataStatus.ACTIVE) {
            throw new BusinessException(code, p == null ? String.valueOf(after) : p.code());
        }
    }

    /**
     * 工位：要是工位、去重；只能挂型号能做的工序对应的工位；报废、已处置的设备不能挂；
     * 新加的工位要是启用的（已经挂着的不再检查）。
     */
    private static List<Long> stations(Equipment x, List<Long> ids, List<Long> before, Refs refs) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        if (!x.getAssetStatus().mountable()) {
            throw BusinessException.conflict("masterdata.equipment.notMountable", x.getCode());
        }
        ModelOption model = x.getModelId() == null ? null : refs.models().get(x.getModelId());
        if (model == null) {
            throw new BusinessException("masterdata.equipment.modelRequiredForStation");
        }
        List<Long> result = List.copyOf(new LinkedHashSet<>(ids));
        for (Long id : result) {
            StationRef s = refs.stations().get(id);
            if (s == null) {
                throw new BusinessException("masterdata.equipment.stationNotFound", String.valueOf(id));
            }
            if (s.operationId() == null || !model.operationIds().contains(s.operationId())) {
                throw new BusinessException("masterdata.equipment.stationOperationMismatch", s.code(), model.code());
            }
            if (!before.contains(id)) {
                requireActive(s.status(), "masterdata.equipment.stationNotActive", s.code());
            }
        }
        return result;
    }

    /** 启用前必填：名称、型号。 */
    private static Completeness completeness(Equipment x) {
        return Completeness.check()
                .require("name", "masterdata.equipment.field.name", x.getName())
                .require("modelId", "masterdata.equipment.field.model", x.getModelId());
    }

    private static void checkModelActive(Equipment x, Refs refs) {
        ModelOption m = refs.models().get(x.getModelId());
        if (m != null && m.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.equipment.modelNotActive", m.code());
        }
    }

    private static void requireActive(DataStatus status, String code, String label) {
        if (status != DataStatus.ACTIVE) {
            throw new BusinessException(code, label);
        }
    }

    private static boolean changed(Long before, Long after) {
        return after != null && !Objects.equals(before, after);
    }

    // ---------- 读写 ----------

    private void saveStations(long id, List<Long> stations) {
        for (Long station : stations) {
            jdbc.sql("insert into masterdata.equipment_station (equipment_id, station_id) values (:e, :s)")
                    .param("e", id).param("s", station).update();
        }
    }

    /** equipmentId 为空时取全部 */
    private Map<Long, List<Long>> stationsOf(Long equipmentId) {
        Map<Long, List<Long>> result = new HashMap<>();
        jdbc.sql("""
                        select es.equipment_id, es.station_id from masterdata.equipment_station es
                        join masterdata.plant_unit s on s.id = es.station_id
                        where (cast(:id as bigint) is null or es.equipment_id = :id)
                        order by es.equipment_id, s.sort_order, s.code""")
                .param("id", equipmentId)
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        return result;
    }

    private void log(long id, AssetStatus from, AssetStatus to, LocalDate on, String remark) {
        jdbc.sql("""
                        insert into masterdata.equipment_asset_log (equipment_id, from_status, to_status, changed_on,
                            remark, changed_by)
                        values (:id, :from, :to, :on, :remark, :by)""")
                .param("id", id).param("from", from == null ? null : from.name()).param("to", to.name())
                .param("on", on).param("remark", remark).param("by", CurrentUser.username()).update();
    }

    private void changeStatus(Equipment x, DataStatus next) {
        DataStatus before = x.getStatus();
        x.setStatus(next);
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.getId(), AuditLog.UPDATE, x.getCode(),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    // ---------- 引用的数据 ----------

    private record Refs(Map<Long, ModelOption> models, Map<Long, StationRef> stations,
                        Map<Long, PlaceOption> workshops, Map<Long, PlaceOption> envZones,
                        Map<Long, PlaceOption> users, Map<Long, PlaceOption> departments) {
    }

    private Refs refs() {
        Map<Long, List<Long>> modelOps = new HashMap<>();
        jdbc.sql("select model_id, operation_id from masterdata.equipment_model_operation order by model_id, sort_order")
                .query((rs, i) -> modelOps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        Map<Long, ModelOption> models = new LinkedHashMap<>();
        jdbc.sql("""
                        select m.id, m.code, m.name, m.category, s.name, m.status from masterdata.equipment_model m
                        left join masterdata.supplier s on s.id = m.supplier_id
                        where not m.deleted order by m.code""")
                .query((rs, i) -> new ModelOption(rs.getLong(1), rs.getString(2), rs.getString(3),
                        EquipmentCategory.valueOf(rs.getString(4)), rs.getString(5),
                        modelOps.getOrDefault(rs.getLong(1), List.of()), DataStatus.valueOf(rs.getString(6))))
                .list().forEach(m -> models.put(m.id(), m));
        Map<Long, StationRef> stations = new LinkedHashMap<>();
        jdbc.sql("""
                        select s.id, s.code, s.name, l.code, l.name, w.name, o.id, o.code, o.names::text, s.status
                        from masterdata.plant_unit s
                        join masterdata.plant_unit l on l.id = s.parent_id
                        left join masterdata.plant_unit w on w.id = s.workshop_id
                        left join masterdata.operation o on o.id = s.operation_id and not o.deleted
                        where s.kind = 'STATION' and not s.deleted
                        order by l.code, s.sort_order, s.code""")
                .query((rs, i) -> new StationRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), (Long) rs.getObject(7), rs.getString(8),
                        rs.getString(9) == null ? Map.of() : json.readValue(rs.getString(9), NAMES),
                        DataStatus.valueOf(rs.getString(10))))
                .list().forEach(s -> stations.put(s.id(), s));
        Map<Long, PlaceOption> workshops = places("""
                select id, code, name, status from masterdata.plant_unit
                where kind = 'WORKSHOP' and not deleted order by sort_order, code""");
        Map<Long, PlaceOption> envZones = places("""
                select id, code, name, status from masterdata.env_zone where not deleted order by code""");
        Map<Long, PlaceOption> users = places("""
                select id, username, display_name, case when enabled then 'ACTIVE' else 'INACTIVE' end
                from platform.user_account where not deleted order by username""");
        Map<Long, PlaceOption> departments = places("""
                select id, code, name, status from platform.org_unit where not deleted order by sort_order, code""");
        return new Refs(models, stations, workshops, envZones, users, departments);
    }

    private Map<Long, PlaceOption> places(String sql) {
        Map<Long, PlaceOption> result = new LinkedHashMap<>();
        jdbc.sql(sql).query((rs, i) -> new PlaceOption(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(p -> result.put(p.id(), p));
        return result;
    }

    private static EquipmentView view(Equipment x, List<Long> stationIds, Refs refs) {
        ModelOption m = x.getModelId() == null ? null : refs.models().get(x.getModelId());
        List<StationRef> stations = stationIds.stream().map(refs.stations()::get).filter(Objects::nonNull).toList();
        PlaceOption workshop = x.getWorkshopId() == null ? null : refs.workshops().get(x.getWorkshopId());
        PlaceOption zone = x.getEnvZoneId() == null ? null : refs.envZones().get(x.getEnvZoneId());
        PlaceOption user = x.getResponsibleUserId() == null ? null : refs.users().get(x.getResponsibleUserId());
        PlaceOption dept = x.getDepartmentId() == null ? null : refs.departments().get(x.getDepartmentId());
        return new EquipmentView(x.getId(), x.getCode(), x.getName(), x.getModelId(), m == null ? null : m.code(),
                m == null ? null : m.name(), m == null ? null : m.category(), m == null ? null : m.supplierName(),
                x.getGrade(), x.getAssetStatus(), x.getAssetNo(), x.getSerialNo(), x.getManufactureDate(),
                x.getArrivalDate(), x.getAcceptanceDate(), stations, x.getWorkshopId(),
                workshop == null ? null : workshop.name(), x.getEnvZoneId(), zone == null ? null : zone.name(),
                x.getResponsibleUserId(), user == null ? null : user.name(), x.getDepartmentId(),
                dept == null ? null : dept.name(), x.getStatus(), completeness(x).missingFields(), x.getRemark(),
                x.getExt(), x.getVersion(), x.getUpdatedBy(), x.getUpdatedAt());
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Equipment>lambdaQuery().eq(Equipment::getCode, code.strip()));
    }

    private Equipment load(long id) {
        Equipment x = mapper.selectById(id);
        if (x == null) {
            throw BusinessException.notFound("masterdata.equipment.notFound", id);
        }
        return x;
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
