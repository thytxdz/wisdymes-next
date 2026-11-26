package com.wisdytech.mes.equipment.tooling;

import com.wisdytech.mes.equipment.history.AssetEvents;
import com.wisdytech.mes.equipment.history.AssetEvents.AssetType;
import com.wisdytech.mes.equipment.history.AssetEvents.EventType;
import com.wisdytech.mes.equipment.repair.RepairService;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.EquipmentOption;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.InstallRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.InstallationView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ModelOption;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.Mounted;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.PositionRow;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.PositionView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.RemoveRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.RemovedTo;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ReplaceRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SavePositions;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SaveTooling;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ScrapRequest;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.SlotView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ToolingSearch;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ToolingState;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.ToolingView;
import com.wisdytech.mes.equipment.tooling.ToolingDtos.TypeOption;
import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.masterdata.EquipmentDirectory.EquipmentAsset;
import com.wisdytech.mes.masterdata.EquipmentDirectory.ModelRef;
import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 工装台账与装机的业务规则（2026-11-26 决策）：
 * <ul>
 *   <li>工装一件一条，型号用物料（物料类型"工装备件"、启用的）；编码在未删除的工装里唯一；</li>
 *   <li>工装位置挂在设备型号上，同型号每台设备都有；一件工装同时只装一个位置、一个位置同时只装一件；</li>
 *   <li>只有闲置的工装能装；装上后"在用"；拆下时选去向：闲置、待修（自动建维修工单，状态"维修中"）、报废；</li>
 *   <li>更换 = 拆下旧的 + 装上新的，在一个事务里；报废只能是没装在设备上、没有进行中维修工单的；</li>
 *   <li>删除：只有从来没装过、没有维修工单的才能删（软删除）；装过的只能报废；</li>
 *   <li>每个动作都写审计日志和资产履历（工装、设备两边）。</li>
 * </ul>
 */
@Service
class ToolingService {

    static final String ENTITY = "equipment.tooling";
    static final String POSITION_ENTITY = "equipment.toolingPosition";
    static final String TOOLING_TYPE = "TOOLING_SPARE";
    private static final String COLUMNS = """
            id, code, material_id, material_code, name, serial_no, state, responsible, received_date, remark, version,
            created_by, created_at, updated_by, updated_at""";

    private final JdbcClient jdbc;
    private final EquipmentDirectory equipment;
    private final MaterialCatalog materials;
    private final RepairService repairs;
    private final AssetEvents events;
    private final AuditLog audit;

    ToolingService(JdbcClient jdbc, EquipmentDirectory equipment, MaterialCatalog materials, RepairService repairs,
                   AssetEvents events, AuditLog audit) {
        this.jdbc = jdbc;
        this.equipment = equipment;
        this.materials = materials;
        this.repairs = repairs;
        this.events = events;
        this.audit = audit;
    }

    private record Row(long id, String code, long materialId, String materialCode, String name, String serialNo,
                       ToolingState state, String responsible, java.time.LocalDate receivedDate, String remark,
                       int version, String createdBy, OffsetDateTime createdAt, String updatedBy,
                       OffsetDateTime updatedAt) {
    }

    private static Row row(ResultSet rs, int i) throws SQLException {
        return new Row(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getString(5),
                rs.getString(6), ToolingState.valueOf(rs.getString(7)), rs.getString(8),
                rs.getObject(9, java.time.LocalDate.class), rs.getString(10), rs.getInt(11), rs.getString(12),
                rs.getObject(13, OffsetDateTime.class), rs.getString(14), rs.getObject(15, OffsetDateTime.class));
    }

    // ---------- 选项 ----------

    @Transactional(readOnly = true)
    List<ModelOption> models(String keyword) {
        return equipment.activeModels(keyword).stream().map(m -> new ModelOption(m.id(), m.code(), m.name())).toList();
    }

    @Transactional(readOnly = true)
    List<TypeOption> types(String keyword) {
        return materials.searchActive(keyword, TOOLING_TYPE, 50).stream()
                .map(m -> new TypeOption(m.id(), m.code(), m.name(), m.spec())).toList();
    }

    @Transactional(readOnly = true)
    List<EquipmentOption> equipmentOptions(String keyword) {
        return equipment.serviceableAssets(null, keyword, 50).stream()
                .map(e -> new EquipmentOption(e.id(), e.code(), e.name(), e.modelId(), e.modelCode())).toList();
    }

    // ---------- 工装位置 ----------

    @Transactional(readOnly = true)
    List<PositionView> positions(long modelId) {
        return jdbc.sql("""
                        select id, model_id, code, name, sort_order, remark, version from equipment.tooling_position
                        where model_id = :m order by sort_order, code""")
                .param("m", modelId)
                .query((rs, i) -> new PositionView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getString(6), rs.getInt(7)))
                .list();
    }

    /** 一次保存一个型号的全部位置；任何一行版本冲突整批回滚；装过工装的位置不能删 */
    @Transactional
    List<PositionView> savePositions(SavePositions in) {
        ModelRef model = equipment.findModel(in.modelId())
                .orElseThrow(() -> BusinessException.notFound("equipment.position.modelNotFound"));
        List<PositionView> before = positions(model.id());
        Map<Long, PositionView> existing = new HashMap<>();
        before.forEach(p -> existing.put(p.id(), p));
        Set<String> codes = new HashSet<>();
        for (PositionRow r : in.rows()) {
            if (!codes.add(r.code().strip().toUpperCase())) {
                throw BusinessException.conflict("equipment.position.codeDuplicated", r.code());
            }
        }
        Set<Long> kept = new HashSet<>();
        in.rows().stream().filter(r -> r.id() != null).forEach(r -> kept.add(r.id()));
        String user = CurrentUser.username();
        for (PositionView p : before) {
            if (!kept.contains(p.id())) {
                boolean used = jdbc.sql("select exists (select 1 from equipment.tooling_installation where position_id = :p)")
                        .param("p", p.id()).query(Boolean.class).single();
                if (used) {
                    throw BusinessException.conflict("equipment.position.inUse", p.code());
                }
                jdbc.sql("delete from equipment.tooling_position where id = :id").param("id", p.id()).update();
            }
        }
        try {
            for (PositionRow r : in.rows()) {
                String code = r.code().strip();
                int sort = r.sortOrder() == null ? 0 : r.sortOrder();
                if (r.id() == null) {
                    jdbc.sql("""
                                    insert into equipment.tooling_position (model_id, code, name, sort_order, remark,
                                        created_by, created_at, updated_by, updated_at)
                                    values (:m, :c, :n, :s, :r, :u, now(), :u, now())""")
                            .param("m", model.id()).param("c", code).param("n", r.name().strip()).param("s", sort)
                            .param("r", text(r.remark())).param("u", user).update();
                } else {
                    PositionView old = existing.get(r.id());
                    if (old == null) {
                        throw BusinessException.notFound("equipment.position.notFound");
                    }
                    if (r.version() == null || r.version() != old.version()) {
                        throw BusinessException.staleVersion();
                    }
                    jdbc.sql("""
                                    update equipment.tooling_position set code = :c, name = :n, sort_order = :s,
                                        remark = :r, version = version + 1, updated_by = :u, updated_at = now()
                                    where id = :id and version = :v""")
                            .param("c", code).param("n", r.name().strip()).param("s", sort).param("r", text(r.remark()))
                            .param("u", user).param("id", r.id()).param("v", old.version()).update();
                }
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("equipment.position.codeDuplicated", "");
        }
        List<PositionView> after = positions(model.id());
        audit.record(POSITION_ENTITY, model.id(), AuditLog.UPDATE, model.code(), Map.of("before", before, "after", after));
        return after;
    }

    // ---------- 工装台账 ----------

    @Transactional(readOnly = true)
    PageResult<ToolingView> search(ToolingSearch s) {
        int page = s.page() == null || s.page() < 1 ? 1 : s.page();
        int size = s.size() == null || s.size() < 1 ? 20 : Math.min(s.size(), 200);
        Map<String, Object> params = new HashMap<>();
        params.put("k", StringUtils.hasText(s.keyword()) ? "%" + s.keyword().strip().toUpperCase() + "%" : null);
        params.put("st", s.state() == null ? null : s.state().name());
        params.put("m", s.materialId());
        params.put("e", s.equipmentId());
        String where = " " + " " + """
                 where not deleted
                   and (cast(:k as text) is null or upper(code) like :k or upper(name) like :k
                        or upper(coalesce(serial_no, '')) like :k or upper(material_code) like :k)
                   and (cast(:st as text) is null or state = :st)
                   and (cast(:m as bigint) is null or material_id = :m)
                   and (cast(:e as bigint) is null or exists (select 1 from equipment.tooling_installation i
                        where i.tooling_id = tooling.id and i.removed_at is null and i.equipment_id = :e))""";
        long total = jdbc.sql("select count(*) from equipment.tooling" + where).params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql("select " + COLUMNS + " from equipment.tooling" + where
                        + " order by code limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) (page - 1) * size)
                .query(ToolingService::row).list();
        Map<Long, Optional<MaterialInfo>> cache = new HashMap<>();
        Map<Long, Mounted> mounted = mounted(rows.stream().map(Row::id).toList());
        return new PageResult<>(rows.stream().map(r -> view(r, cache, mounted.get(r.id()))).toList(), total, page, size);
    }

    @Transactional(readOnly = true)
    ToolingView get(long id) {
        Row r = load(id);
        return view(r, new HashMap<>(), mounted(List.of(id)).get(id));
    }

    private ToolingView view(Row r, Map<Long, Optional<MaterialInfo>> cache, Mounted mounted) {
        Optional<MaterialInfo> m = cache.computeIfAbsent(r.materialId(), materials::findById);
        return new ToolingView(r.id(), r.code(), r.materialId(), r.materialCode(), m.map(MaterialInfo::name).orElse(null),
                r.name(), r.serialNo(), r.state(), r.responsible(), r.receivedDate(), r.remark(), mounted, r.version(),
                r.createdBy(), r.createdAt(), r.updatedBy(), r.updatedAt());
    }

    private Map<Long, Mounted> mounted(List<Long> toolingIds) {
        Map<Long, Mounted> result = new HashMap<>();
        if (toolingIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        select i.tooling_id, i.id, i.equipment_id, i.equipment_code, p.id, p.code, p.name, i.installed_at
                        from equipment.tooling_installation i
                        join equipment.tooling_position p on p.id = i.position_id
                        where i.removed_at is null and i.tooling_id in (:ids)""")
                .param("ids", toolingIds)
                .query((rs, i) -> result.put(rs.getLong(1), new Mounted(rs.getLong(2), rs.getLong(3), rs.getString(4),
                        rs.getLong(5), rs.getString(6), rs.getString(7), rs.getObject(8, OffsetDateTime.class))))
                .list();
        return result;
    }

    private Row load(long id) {
        return jdbc.sql("select " + COLUMNS + " from equipment.tooling where id = :id and not deleted")
                .param("id", id).query(ToolingService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.tooling.notFound"));
    }

    private Row lock(long id) {
        return jdbc.sql("select " + COLUMNS + " from equipment.tooling where id = :id and not deleted for update")
                .param("id", id).query(ToolingService::row).optional()
                .orElseThrow(() -> BusinessException.notFound("equipment.tooling.notFound"));
    }

    private MaterialInfo toolingType(long materialId) {
        MaterialInfo m = materials.findById(materialId)
                .orElseThrow(() -> BusinessException.notFound("equipment.tooling.typeNotFound"));
        if (!TOOLING_TYPE.equals(m.type())) {
            throw new BusinessException("equipment.tooling.typeNotTooling", m.code());
        }
        return m;
    }

    @Transactional
    ToolingView create(SaveTooling in) {
        MaterialInfo m = toolingType(in.materialId());
        if (!m.isReferenceable()) {
            throw new BusinessException("equipment.tooling.typeInactive", m.code());
        }
        String code = in.code().strip();
        checkCode(code, null);
        String name = StringUtils.hasText(in.name()) ? in.name().strip() : m.name();
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into equipment.tooling (code, material_id, material_code, name, serial_no, responsible,
                            received_date, remark, created_by, created_at, updated_by, updated_at)
                        values (:c, :m, :mc, :n, :sn, :r, :d, :rm, :u, now(), :u, now()) returning id""")
                .param("c", code).param("m", m.id()).param("mc", m.code()).param("n", name)
                .param("sn", text(in.serialNo())).param("r", text(in.responsible())).param("d", in.receivedDate())
                .param("rm", text(in.remark())).param("u", user).query(Long.class).single();
        ToolingView created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", created));
        return created;
    }

    @Transactional
    ToolingView update(long id, SaveTooling in) {
        Row r = lock(id);
        if (in.version() == null || in.version() != r.version()) {
            throw BusinessException.staleVersion();
        }
        if (r.state() == ToolingState.SCRAPPED) {
            throw BusinessException.conflict("equipment.tooling.scrapped", r.code());
        }
        ToolingView before = get(id);
        String code = in.code().strip();
        if (!code.equals(r.code())) {
            checkCode(code, id);
        }
        MaterialInfo m = toolingType(in.materialId());
        if (m.id() != r.materialId()) {
            if (hasHistory(id)) {
                throw BusinessException.conflict("equipment.tooling.typeLocked", r.code());
            }
            if (!m.isReferenceable()) {
                throw new BusinessException("equipment.tooling.typeInactive", m.code());
            }
        }
        String name = StringUtils.hasText(in.name()) ? in.name().strip() : m.name();
        jdbc.sql("""
                        update equipment.tooling set code = :c, material_id = :m, material_code = :mc, name = :n,
                            serial_no = :sn, responsible = :r, received_date = :d, remark = :rm, version = version + 1,
                            updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("c", code).param("m", m.id()).param("mc", m.code()).param("n", name)
                .param("sn", text(in.serialNo())).param("r", text(in.responsible())).param("d", in.receivedDate())
                .param("rm", text(in.remark())).param("u", CurrentUser.username()).param("id", id).update();
        ToolingView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        Row r = lock(id);
        if (hasHistory(id)) {
            throw BusinessException.conflict("equipment.tooling.hasHistory", r.code());
        }
        ToolingView before = get(id);
        jdbc.sql("update equipment.tooling set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, r.code(), Map.of("before", before));
    }

    /** 装过、或者有过维修工单、检查任务 */
    private boolean hasHistory(long id) {
        return jdbc.sql("""
                        select exists (select 1 from equipment.tooling_installation where tooling_id = :id)
                            or exists (select 1 from equipment.repair_order where asset_type = 'TOOLING' and asset_id = :id)
                            or exists (select 1 from equipment.care_task where asset_type = 'TOOLING' and asset_id = :id)""")
                .param("id", id).query(Boolean.class).single();
    }

    private void checkCode(String code, Long self) {
        boolean dup = jdbc.sql("""
                        select exists (select 1 from equipment.tooling where not deleted and upper(code) = upper(:c)
                            and (cast(:self as bigint) is null or id <> :self))""")
                .param("c", code).param("self", self).query(Boolean.class).single();
        if (dup) {
            throw BusinessException.conflict("equipment.tooling.codeDuplicated", code);
        }
    }

    // ---------- 装机 ----------

    @Transactional(readOnly = true)
    List<SlotView> slots(long equipmentId) {
        EquipmentAsset e = equipment.findAsset(equipmentId)
                .orElseThrow(() -> BusinessException.notFound("equipment.tooling.equipmentNotFound"));
        if (e.modelId() == null) {
            return List.of();
        }
        return jdbc.sql("""
                        select p.id, p.code, p.name, t.id, t.code, t.name, i.id, i.installed_at
                        from equipment.tooling_position p
                        left join equipment.tooling_installation i on i.position_id = p.id and i.equipment_id = :e
                            and i.removed_at is null
                        left join equipment.tooling t on t.id = i.tooling_id
                        where p.model_id = :m order by p.sort_order, p.code""")
                .param("e", equipmentId).param("m", e.modelId())
                .query((rs, i) -> new SlotView(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4),
                        rs.getString(5), rs.getString(6), (Long) rs.getObject(7), rs.getObject(8, OffsetDateTime.class)))
                .list();
    }

    @Transactional(readOnly = true)
    List<InstallationView> installations(Long toolingId, Long equipmentId) {
        return jdbc.sql("""
                        select i.id, t.id, t.code, t.name, i.equipment_id, i.equipment_code, p.id, p.code, p.name,
                            i.installed_by, i.installed_at, i.removed_by, i.removed_at, i.removed_to, i.remove_reason
                        from equipment.tooling_installation i
                        join equipment.tooling t on t.id = i.tooling_id
                        join equipment.tooling_position p on p.id = i.position_id
                        where (cast(:t as bigint) is null or i.tooling_id = :t)
                          and (cast(:e as bigint) is null or i.equipment_id = :e)
                        order by i.installed_at desc, i.id desc limit 500""")
                .param("t", toolingId).param("e", equipmentId)
                .query((rs, i) -> new InstallationView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getLong(5), rs.getString(6), rs.getLong(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getObject(11, OffsetDateTime.class), rs.getString(12),
                        rs.getObject(13, OffsetDateTime.class),
                        rs.getString(14) == null ? null : RemovedTo.valueOf(rs.getString(14)), rs.getString(15)))
                .list();
    }

    @Transactional
    ToolingView install(long toolingId, InstallRequest in) {
        Row t = lock(toolingId);
        if (in.version() != t.version()) {
            throw BusinessException.staleVersion();
        }
        doInstall(t, in.equipmentId(), in.positionId());
        return get(toolingId);
    }

    @Transactional
    ToolingView remove(long toolingId, RemoveRequest in) {
        Row t = lock(toolingId);
        if (in.version() != t.version()) {
            throw BusinessException.staleVersion();
        }
        doRemove(t, in.to(), in.reason());
        return get(toolingId);
    }

    /** 更换：位置上现在装的工装拆下（去向 to），装上新工装 */
    @Transactional
    List<SlotView> replace(ReplaceRequest in) {
        Long current = jdbc.sql("""
                        select tooling_id from equipment.tooling_installation
                        where equipment_id = :e and position_id = :p and removed_at is null""")
                .param("e", in.equipmentId()).param("p", in.positionId()).query(Long.class).optional().orElse(null);
        if (current == null) {
            throw BusinessException.conflict("equipment.tooling.positionEmpty");
        }
        if (current.equals(in.newToolingId())) {
            throw BusinessException.conflict("equipment.tooling.sameTooling");
        }
        Row newTooling = lock(in.newToolingId());
        if (newTooling.state() != ToolingState.IDLE) {
            throw BusinessException.conflict("equipment.tooling.notIdle", newTooling.code());
        }
        doRemove(lock(current), in.to(), in.reason());
        doInstall(lock(in.newToolingId()), in.equipmentId(), in.positionId());
        return slots(in.equipmentId());
    }

    private void doInstall(Row t, long equipmentId, long positionId) {
        if (t.state() != ToolingState.IDLE) {
            throw BusinessException.conflict("equipment.tooling.notIdle", t.code());
        }
        EquipmentAsset e = equipment.findAsset(equipmentId)
                .orElseThrow(() -> BusinessException.notFound("equipment.tooling.equipmentNotFound"));
        if (!e.isServiceable()) {
            throw BusinessException.conflict("equipment.tooling.equipmentNotServiceable", e.code());
        }
        PositionView p = jdbc.sql("""
                        select id, model_id, code, name, sort_order, remark, version from equipment.tooling_position
                        where id = :id""")
                .param("id", positionId)
                .query((rs, i) -> new PositionView(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getString(6), rs.getInt(7)))
                .optional().orElseThrow(() -> BusinessException.notFound("equipment.position.notFound"));
        if (e.modelId() == null || p.modelId() != e.modelId()) {
            throw BusinessException.conflict("equipment.tooling.positionNotOfModel", p.code(), e.code());
        }
        String user = CurrentUser.username();
        try {
            jdbc.sql("""
                            insert into equipment.tooling_installation (tooling_id, equipment_id, equipment_code,
                                position_id, installed_by, installed_at)
                            values (:t, :e, :ec, :p, :u, now())""")
                    .param("t", t.id()).param("e", e.id()).param("ec", e.code()).param("p", p.id()).param("u", user)
                    .update();
        } catch (DuplicateKeyException ex) {
            throw BusinessException.conflict("equipment.tooling.positionOccupied", p.code());
        }
        setState(t.id(), ToolingState.IN_USE);
        String summary = t.code() + " → " + e.code() + " / " + p.code() + " " + p.name();
        events.record(AssetType.TOOLING, t.id(), t.code(), EventType.INSTALL, "EQUIPMENT", e.id(), e.code(), summary);
        events.record(AssetType.EQUIPMENT, e.id(), e.code(), EventType.INSTALL, "TOOLING", t.id(), t.code(), summary);
        audit.record(ENTITY, t.id(), AuditLog.UPDATE, t.code(),
                Map.of("action", "install", "equipment", e.code(), "position", p.code()));
    }

    private void doRemove(Row t, RemovedTo to, String reason) {
        if (t.state() != ToolingState.IN_USE) {
            throw BusinessException.conflict("equipment.tooling.notMounted", t.code());
        }
        record Inst(long id, long equipmentId, String equipmentCode, String positionCode) {
        }
        Inst inst = jdbc.sql("""
                        select i.id, i.equipment_id, i.equipment_code, p.code from equipment.tooling_installation i
                        join equipment.tooling_position p on p.id = i.position_id
                        where i.tooling_id = :t and i.removed_at is null""")
                .param("t", t.id())
                .query((rs, i) -> new Inst(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)))
                .optional().orElseThrow(() -> BusinessException.conflict("equipment.tooling.notMounted", t.code()));
        String user = CurrentUser.username();
        jdbc.sql("""
                        update equipment.tooling_installation set removed_by = :u, removed_at = now(), removed_to = :to,
                            remove_reason = :r
                        where id = :id""")
                .param("u", user).param("to", to.name()).param("r", text(reason)).param("id", inst.id()).update();
        String summary = t.code() + " ← " + inst.equipmentCode() + " / " + inst.positionCode() + "，" + to.name()
                + (StringUtils.hasText(reason) ? "：" + reason.strip() : "");
        events.record(AssetType.TOOLING, t.id(), t.code(), EventType.REMOVE, "EQUIPMENT", inst.equipmentId(),
                inst.equipmentCode(), summary);
        events.record(AssetType.EQUIPMENT, inst.equipmentId(), inst.equipmentCode(), EventType.REMOVE, "TOOLING", t.id(),
                t.code(), summary);
        switch (to) {
            case IDLE -> setState(t.id(), ToolingState.IDLE);
            case SCRAPPED -> {
                setState(t.id(), ToolingState.SCRAPPED);
                events.record(AssetType.TOOLING, t.id(), t.code(), EventType.SCRAP, null, null, null, reason);
            }
            case REPAIR -> {
                setState(t.id(), ToolingState.REPAIR);
                repairs.reportForRemovedTooling(t.id(), t.code(), t.name(), reason);
            }
        }
        audit.record(ENTITY, t.id(), AuditLog.UPDATE, t.code(),
                Map.of("action", "remove", "equipment", inst.equipmentCode(), "to", to.name()));
    }

    @Transactional
    ToolingView scrap(long id, ScrapRequest in) {
        Row t = lock(id);
        if (in.version() != t.version()) {
            throw BusinessException.staleVersion();
        }
        if (t.state() == ToolingState.IN_USE) {
            throw BusinessException.conflict("equipment.tooling.removeFirst", t.code());
        }
        if (t.state() == ToolingState.SCRAPPED) {
            throw BusinessException.conflict("equipment.tooling.scrapped", t.code());
        }
        boolean openRepair = jdbc.sql("""
                        select exists (select 1 from equipment.repair_order where asset_type = 'TOOLING' and asset_id = :id
                            and status not in ('CLOSED', 'CANCELLED'))""")
                .param("id", id).query(Boolean.class).single();
        if (openRepair) {
            throw BusinessException.conflict("equipment.tooling.openRepair", t.code());
        }
        setState(id, ToolingState.SCRAPPED);
        events.record(AssetType.TOOLING, id, t.code(), EventType.SCRAP, null, null, null, text(in.reason()));
        audit.record(ENTITY, id, AuditLog.UPDATE, t.code(), Map.of("action", "scrap", "reason", String.valueOf(in.reason())));
        return get(id);
    }

    private void setState(long id, ToolingState state) {
        jdbc.sql("""
                        update equipment.tooling set state = :s, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id""")
                .param("s", state.name()).param("u", CurrentUser.username()).param("id", id).update();
    }

    private static String text(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
