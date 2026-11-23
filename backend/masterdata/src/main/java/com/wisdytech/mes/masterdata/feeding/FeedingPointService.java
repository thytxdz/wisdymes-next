package com.wisdytech.mes.masterdata.feeding;

import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.AllowedInput;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.AllowedView;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.CreatePublicPoint;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.EquipmentOption;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.FeedingPointView;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.FormOptions;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.Kind;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.ModelOption;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.OperationRef;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.Ref;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.TemplateInput;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.TemplateView;
import com.wisdytech.mes.masterdata.feeding.FeedingPointDtos.UpdatePublicPoint;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 上料点的业务规则（2026-11-22 决策）：
 * <ul>
 *   <li>设备型号上定上料点模板，这个型号的每台设备自动带出上料点（编码 = 设备编码-模板编码），不手工改；
 *   设备换型号、模板删掉、设备删除后原来的上料点停用（保留历史）。带出在查询时同步，所以设备、型号怎么改都不会漏；</li>
 *   <li>公共上料点手工建：几台设备共用，关联的设备的型号都要能做这道工序；限定了产线时设备要挂在这条产线的工位上；</li>
 *   <li>允许的物料：具体物料或物料组；同一台设备的同一个物料可以配在多个上料点（A/B 轴接带）；</li>
 *   <li>上料点编码全局不重复。</li>
 * </ul>
 */
@Service
class FeedingPointService {

    static final String ENTITY = "masterdata.feedingPoint";
    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final JsonMapper json;

    FeedingPointService(JdbcClient jdbc, AuditLog audit, JsonMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
    }

    // ---------- 查询 ----------

    @Transactional
    List<FeedingPointView> list() {
        sync();
        return views(null);
    }

    @Transactional(readOnly = true)
    FormOptions formOptions() {
        Lookup l = lookup();
        Map<Long, Integer> equipmentCounts = new HashMap<>();
        l.equipment().values().forEach(e -> {
            if (e.modelId() != null) {
                equipmentCounts.merge(e.modelId(), 1, Integer::sum);
            }
        });
        Map<Long, Integer> templateCounts = new HashMap<>();
        jdbc.sql("select model_id, count(*) from masterdata.equipment_model_feeding_point group by 1")
                .query((rs, i) -> templateCounts.put(rs.getLong(1), rs.getInt(2))).list();
        List<ModelOption> models = jdbc.sql("""
                        select id, code, name, status from masterdata.equipment_model
                        where not deleted and category = 'PRODUCTION' order by code""")
                .query((rs, i) -> new ModelOption(rs.getLong(1), rs.getString(2), rs.getString(3),
                        l.modelOperations().getOrDefault(rs.getLong(1), List.of()),
                        equipmentCounts.getOrDefault(rs.getLong(1), 0), templateCounts.getOrDefault(rs.getLong(1), 0),
                        DataStatus.valueOf(rs.getString(4))))
                .list();
        return new FormOptions(models, List.copyOf(l.equipment().values()), List.copyOf(l.operations().values()),
                List.copyOf(l.lines().values()), refs("""
                        select id, code, name, status from masterdata.material where not deleted order by code"""),
                List.copyOf(l.groups().values()));
    }

    @Transactional(readOnly = true)
    List<TemplateView> templates(long modelId) {
        Lookup l = lookup();
        int count = (int) l.equipment().values().stream().filter(e -> Objects.equals(e.modelId(), modelId)).count();
        Map<Long, List<AllowedView>> allowed = allowed("template_id", l);
        return jdbc.sql("""
                        select id, code, name, operation_id from masterdata.equipment_model_feeding_point
                        where model_id = :m order by sort_order, code""")
                .param("m", modelId)
                .query((rs, i) -> new TemplateView(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Long) rs.getObject(4), allowed.getOrDefault(rs.getLong(1), List.of()), count))
                .list();
    }

    // ---------- 型号模板 ----------

    /** 整体保存一个型号的模板：保留 id 的更新，列表里没有的删除（带出的设备上料点在下次同步时停用） */
    @Transactional
    List<TemplateView> saveTemplates(long modelId, List<TemplateInput> inputs) {
        Lookup l = lookup();
        if (!l.models().containsKey(modelId)) {
            throw BusinessException.notFound("masterdata.feedingPoint.modelNotFound", String.valueOf(modelId));
        }
        List<Long> modelOps = l.modelOperations().getOrDefault(modelId, List.of());
        List<TemplateView> before = templates(modelId);
        Set<Long> existing = new HashSet<>();
        before.forEach(tv -> existing.add(tv.id()));
        Set<String> codes = new HashSet<>();
        for (TemplateInput tp : inputs) {
            if (tp.id() != null && !existing.contains(tp.id())) {
                throw BusinessException.notFound("masterdata.feedingPoint.templateNotFound", String.valueOf(tp.id()));
            }
            if (!codes.add(tp.code().strip().toUpperCase())) {
                throw new BusinessException("masterdata.feedingPoint.templateCodeDuplicated", tp.code().strip());
            }
            if (tp.operationId() != null && !modelOps.contains(tp.operationId())) {
                throw new BusinessException("masterdata.feedingPoint.operationNotOfModel", tp.code().strip());
            }
            checkAllowed(tp.allowed(), l);
        }
        Set<Long> kept = new HashSet<>();
        inputs.stream().map(TemplateInput::id).filter(Objects::nonNull).forEach(kept::add);
        for (Long id : existing) {
            if (!kept.contains(id)) {
                jdbc.sql("delete from masterdata.feeding_point_material where template_id = :id").param("id", id).update();
                jdbc.sql("delete from masterdata.equipment_model_feeding_point where id = :id").param("id", id).update();
            }
        }
        // 编码可能互相对调，先把留下来的都挪到临时编码，再逐个改，避免唯一索引冲突
        for (Long id : kept) {
            jdbc.sql("update masterdata.equipment_model_feeding_point set code = '~' || id where id = :id")
                    .param("id", id).update();
        }
        for (int i = 0; i < inputs.size(); i++) {
            TemplateInput tp = inputs.get(i);
            long id;
            if (tp.id() == null) {
                id = jdbc.sql("""
                                insert into masterdata.equipment_model_feeding_point (model_id, code, name, operation_id,
                                    sort_order)
                                values (:m, :code, :name, :op, :sort) returning id""")
                        .param("m", modelId).param("code", tp.code().strip()).param("name", tp.name().strip())
                        .param("op", tp.operationId()).param("sort", i).query(Long.class).single();
            } else {
                id = tp.id();
                jdbc.sql("""
                                update masterdata.equipment_model_feeding_point set code = :code, name = :name,
                                    operation_id = :op, sort_order = :sort where id = :id""")
                        .param("code", tp.code().strip()).param("name", tp.name().strip()).param("op", tp.operationId())
                        .param("sort", i).param("id", id).update();
            }
            saveAllowed("template_id", id, tp.allowed());
        }
        sync();
        List<TemplateView> after = templates(modelId);
        audit.record(ENTITY, modelId, AuditLog.UPDATE, l.models().get(modelId).code(),
                Map.of("templatesBefore", before, "templatesAfter", after));
        return after;
    }

    // ---------- 公共上料点 ----------

    @Transactional
    FeedingPointView createPublic(CreatePublicPoint r) {
        Lookup l = lookup();
        String code = r.code().strip();
        checkCode(code, null);
        checkPublic(r.operationId(), r.lineId(), r.equipmentIds(), l);
        checkAllowed(r.allowed(), l);
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into masterdata.feeding_point (code, name, kind, operation_id, line_id, status, remark,
                            created_by, created_at, updated_by, updated_at)
                        values (:code, :name, 'PUBLIC', :op, :line, 'ACTIVE', :remark, :u, now(), :u, now()) returning id""")
                .param("code", code).param("name", r.name().strip()).param("op", r.operationId())
                .param("line", r.lineId()).param("remark", text(r.remark())).param("u", user)
                .query(Long.class).single();
        saveEquipment(id, r.equipmentIds());
        saveAllowed("point_id", id, r.allowed());
        FeedingPointView created = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("after", created));
        return created;
    }

    @Transactional
    FeedingPointView updatePublic(long id, UpdatePublicPoint r) {
        FeedingPointView before = loadPublic(id);
        if (before.version() != r.version()) {
            throw BusinessException.staleVersion();
        }
        Lookup l = lookup();
        String code = r.code().strip();
        checkCode(code, id);
        checkPublic(r.operationId(), r.lineId(), r.equipmentIds(), l);
        checkAllowed(r.allowed(), l);
        int updated = jdbc.sql("""
                        update masterdata.feeding_point set code = :code, name = :name, operation_id = :op,
                            line_id = :line, remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("code", code).param("name", r.name().strip()).param("op", r.operationId())
                .param("line", r.lineId()).param("remark", text(r.remark())).param("u", CurrentUser.username())
                .param("id", id).param("v", r.version()).update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        saveEquipment(id, r.equipmentIds());
        saveAllowed("point_id", id, r.allowed());
        FeedingPointView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void deletePublic(long id) {
        FeedingPointView before = loadPublic(id);
        jdbc.sql("delete from masterdata.feeding_point_equipment where point_id = :id").param("id", id).update();
        jdbc.sql("delete from masterdata.feeding_point_material where point_id = :id").param("id", id).update();
        jdbc.sql("update masterdata.feeding_point set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    /** 公共上料点启用、停用（设备上料点的状态由同步决定） */
    @Transactional
    void changeStatus(List<Long> ids, DataStatus next) {
        for (Long id : ids.stream().distinct().toList()) {
            FeedingPointView x = loadPublic(id);
            if (x.status() == next) {
                continue;
            }
            jdbc.sql("""
                            update masterdata.feeding_point set status = :s, version = version + 1, updated_by = :u,
                                updated_at = now() where id = :id""")
                    .param("s", next.name()).param("u", CurrentUser.username()).param("id", id).update();
            audit.record(ENTITY, id, AuditLog.UPDATE, x.code(),
                    Map.of("before", Map.of("status", x.status()), "after", Map.of("status", next)));
        }
    }

    // ---------- 设备上料点的同步 ----------

    /**
     * 按型号模板带出每台设备的上料点：缺的补上，编码、名称、工序跟着设备和模板变；
     * 模板删了、设备删了或换了型号的停用。重复执行结果不变。
     */
    void sync() {
        record Want(long equipmentId, long templateId, String code, String name, Long operationId) {
        }
        List<Want> wants = jdbc.sql("""
                        select e.id, t.id, e.code || '-' || t.code, t.name,
                               coalesce(t.operation_id, (select min(o.operation_id) from masterdata.equipment_model_operation o
                                   where o.model_id = e.model_id
                                   having count(*) = 1))
                        from masterdata.equipment e
                        join masterdata.equipment_model_feeding_point t on t.model_id = e.model_id
                        where not e.deleted""")
                .query((rs, i) -> new Want(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        (Long) rs.getObject(5)))
                .list();
        record Have(long id, long equipmentId, Long templateId, String code, String name, Long operationId,
                    String status) {
        }
        Map<String, Have> have = new HashMap<>();
        List<Have> orphans = new ArrayList<>();
        jdbc.sql("""
                        select id, equipment_id, template_id, code, name, operation_id, status from masterdata.feeding_point
                        where kind = 'EQUIPMENT' and not deleted""")
                .query((rs, i) -> new Have(rs.getLong(1), rs.getLong(2), (Long) rs.getObject(3), rs.getString(4),
                        rs.getString(5), (Long) rs.getObject(6), rs.getString(7)))
                .list().forEach(h -> {
                    if (h.templateId() == null) {
                        orphans.add(h);
                    } else {
                        have.put(h.equipmentId() + ":" + h.templateId(), h);
                    }
                });
        Set<String> wanted = new HashSet<>();
        for (Want w : wants) {
            String key = w.equipmentId() + ":" + w.templateId();
            wanted.add(key);
            Have h = have.get(key);
            if (h == null) {
                if (codeTaken(w.code(), null)) {
                    continue;
                }
                jdbc.sql("""
                                insert into masterdata.feeding_point (code, name, kind, equipment_id, template_id,
                                    operation_id, status, created_by, created_at, updated_by, updated_at)
                                values (:code, :name, 'EQUIPMENT', :e, :t, :op, 'ACTIVE', :u, now(), :u, now())""")
                        .param("code", w.code()).param("name", w.name()).param("e", w.equipmentId())
                        .param("t", w.templateId()).param("op", w.operationId()).param("u", CurrentUser.username())
                        .update();
            } else if (!h.code().equals(w.code()) || !h.name().equals(w.name())
                    || !Objects.equals(h.operationId(), w.operationId()) || !"ACTIVE".equals(h.status())) {
                if (!h.code().equals(w.code()) && codeTaken(w.code(), h.id())) {
                    continue;
                }
                jdbc.sql("""
                                update masterdata.feeding_point set code = :code, name = :name, operation_id = :op,
                                    status = 'ACTIVE', version = version + 1, updated_at = now() where id = :id""")
                        .param("code", w.code()).param("name", w.name()).param("op", w.operationId())
                        .param("id", h.id()).update();
            }
        }
        List<Long> stale = new ArrayList<>();
        have.forEach((key, h) -> {
            if (!wanted.contains(key) && !"INACTIVE".equals(h.status())) {
                stale.add(h.id());
            }
        });
        orphans.stream().filter(h -> !"INACTIVE".equals(h.status())).forEach(h -> stale.add(h.id()));
        if (!stale.isEmpty()) {
            jdbc.sql("""
                            update masterdata.feeding_point set status = 'INACTIVE', version = version + 1, updated_at = now()
                            where id in (:ids)""")
                    .param("ids", stale).update();
        }
    }

    // ---------- 规则 ----------

    private void checkCode(String code, Long selfId) {
        if (codeTaken(code, selfId)) {
            throw BusinessException.conflict("masterdata.feedingPoint.codeDuplicated", code);
        }
    }

    private boolean codeTaken(String code, Long selfId) {
        return jdbc.sql("""
                        select exists (select 1 from masterdata.feeding_point where lower(code) = lower(:code)
                                       and not deleted and (cast(:id as bigint) is null or id <> :id))""")
                .param("code", code).param("id", selfId).query(Boolean.class).single();
    }

    /** 工序、产线存在；每台设备的型号能做这道工序；限定了产线时设备要挂在这条产线的工位上 */
    private void checkPublic(Long operationId, Long lineId, List<Long> equipmentIds, Lookup l) {
        if (!l.operations().containsKey(operationId)) {
            throw BusinessException.notFound("masterdata.feedingPoint.operationNotFound", String.valueOf(operationId));
        }
        if (lineId != null && !l.lines().containsKey(lineId)) {
            throw BusinessException.notFound("masterdata.feedingPoint.lineNotFound", String.valueOf(lineId));
        }
        for (Long id : new LinkedHashSet<>(equipmentIds)) {
            EquipmentOption e = l.equipment().get(id);
            if (e == null) {
                throw BusinessException.notFound("masterdata.feedingPoint.equipmentNotFound", String.valueOf(id));
            }
            if (!e.operationIds().contains(operationId)) {
                throw new BusinessException("masterdata.feedingPoint.equipmentOperation", e.code(),
                        l.operations().get(operationId).code());
            }
            if (lineId != null && !e.lineIds().contains(lineId)) {
                throw new BusinessException("masterdata.feedingPoint.equipmentLine", e.code(), l.lines().get(lineId).code());
            }
        }
    }

    private void checkAllowed(List<AllowedInput> allowed, Lookup l) {
        if (allowed == null) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (AllowedInput a : allowed) {
            if ((a.materialId() == null) == (a.materialGroupId() == null)) {
                throw new BusinessException("masterdata.feedingPoint.allowedInvalid");
            }
            if (a.materialId() != null && !l.materials().containsKey(a.materialId())) {
                throw BusinessException.notFound("masterdata.feedingPoint.materialNotFound", String.valueOf(a.materialId()));
            }
            if (a.materialGroupId() != null && !l.groups().containsKey(a.materialGroupId())) {
                throw BusinessException.notFound("masterdata.feedingPoint.groupNotFound", String.valueOf(a.materialGroupId()));
            }
            if (!seen.add(a.materialId() + "/" + a.materialGroupId())) {
                throw new BusinessException("masterdata.feedingPoint.allowedDuplicated");
            }
        }
    }

    // ---------- 读写 ----------

    private void saveEquipment(long pointId, List<Long> equipmentIds) {
        jdbc.sql("delete from masterdata.feeding_point_equipment where point_id = :id").param("id", pointId).update();
        for (Long e : new LinkedHashSet<>(equipmentIds)) {
            jdbc.sql("insert into masterdata.feeding_point_equipment (point_id, equipment_id) values (:p, :e)")
                    .param("p", pointId).param("e", e).update();
        }
    }

    /** owner 是 template_id 或 point_id */
    private void saveAllowed(String owner, long ownerId, List<AllowedInput> allowed) {
        jdbc.sql("delete from masterdata.feeding_point_material where " + owner + " = :id").param("id", ownerId).update();
        List<AllowedInput> list = allowed == null ? List.of() : allowed;
        for (int i = 0; i < list.size(); i++) {
            jdbc.sql("insert into masterdata.feeding_point_material (" + owner + ", material_id, material_group_id,"
                            + " sort_order) values (:o, :m, :g, :s)")
                    .param("o", ownerId).param("m", list.get(i).materialId()).param("g", list.get(i).materialGroupId())
                    .param("s", i).update();
        }
    }

    private Map<Long, List<AllowedView>> allowed(String owner, Lookup l) {
        Map<Long, List<AllowedView>> result = new HashMap<>();
        jdbc.sql("select " + owner + ", material_id, material_group_id from masterdata.feeding_point_material where "
                        + owner + " is not null order by sort_order")
                .query((rs, i) -> {
                    Long m = (Long) rs.getObject(2);
                    Long g = (Long) rs.getObject(3);
                    Ref r = m != null ? l.materials().get(m) : l.groups().get(g);
                    return result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new AllowedView(m, g,
                            r == null ? null : r.code(), r == null ? null : r.name()));
                })
                .list();
        return result;
    }

    private FeedingPointView get(long id) {
        List<FeedingPointView> found = views(id);
        if (found.isEmpty()) {
            throw BusinessException.notFound("masterdata.feedingPoint.notFound", String.valueOf(id));
        }
        return found.getFirst();
    }

    private FeedingPointView loadPublic(long id) {
        FeedingPointView x = get(id);
        if (x.kind() != Kind.PUBLIC) {
            throw new BusinessException("masterdata.feedingPoint.notPublic", x.code());
        }
        return x;
    }

    private List<FeedingPointView> views(Long id) {
        Lookup l = lookup();
        Map<Long, List<AllowedView>> byTemplate = allowed("template_id", l);
        Map<Long, List<AllowedView>> byPoint = allowed("point_id", l);
        Map<Long, List<Ref>> equipmentOf = new HashMap<>();
        jdbc.sql("select point_id, equipment_id from masterdata.feeding_point_equipment")
                .query((rs, i) -> {
                    EquipmentOption e = l.equipment().get(rs.getLong(2));
                    if (e != null) {
                        equipmentOf.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                                .add(new Ref(e.id(), e.code(), e.name(), e.status()));
                    }
                    return null;
                })
                .list();
        return jdbc.sql("""
                        select id, code, name, kind, equipment_id, template_id, operation_id, line_id, status, remark,
                               version, updated_by, updated_at
                        from masterdata.feeding_point where not deleted and (cast(:id as bigint) is null or id = :id)
                        order by code""")
                .param("id", id)
                .query((rs, i) -> {
                    Kind kind = Kind.valueOf(rs.getString(4));
                    Long equipmentId = (Long) rs.getObject(5);
                    Long templateId = (Long) rs.getObject(6);
                    Long op = (Long) rs.getObject(7);
                    Long line = (Long) rs.getObject(8);
                    OperationRef o = op == null ? null : l.operations().get(op);
                    Ref ln = line == null ? null : l.lines().get(line);
                    List<Ref> equipment;
                    if (kind == Kind.EQUIPMENT) {
                        EquipmentOption e = equipmentId == null ? null : l.equipment().get(equipmentId);
                        equipment = e == null ? List.of() : List.of(new Ref(e.id(), e.code(), e.name(), e.status()));
                    } else {
                        equipment = equipmentOf.getOrDefault(rs.getLong(1), List.of());
                    }
                    List<AllowedView> allowedList = kind == Kind.EQUIPMENT
                            ? (templateId == null ? List.of() : byTemplate.getOrDefault(templateId, List.of()))
                            : byPoint.getOrDefault(rs.getLong(1), List.of());
                    return new FeedingPointView(rs.getLong(1), rs.getString(2), rs.getString(3), kind, templateId, op,
                            o == null ? null : o.code(), o == null ? Map.of() : o.names(), line,
                            ln == null ? null : (ln.name() == null ? ln.code() : ln.name()), equipment, allowedList,
                            DataStatus.valueOf(rs.getString(9)), rs.getString(10), rs.getInt(11), rs.getString(12),
                            rs.getObject(13, OffsetDateTime.class));
                })
                .list();
    }

    // ---------- 引用的数据 ----------

    private record Lookup(Map<Long, Ref> models, Map<Long, List<Long>> modelOperations,
                          Map<Long, EquipmentOption> equipment, Map<Long, OperationRef> operations, Map<Long, Ref> lines,
                          Map<Long, Ref> materials, Map<Long, Ref> groups) {
    }

    private Lookup lookup() {
        Map<Long, Ref> models = new LinkedHashMap<>();
        refs("select id, code, name, status from masterdata.equipment_model where not deleted order by code")
                .forEach(r -> models.put(r.id(), r));
        Map<Long, List<Long>> modelOps = new HashMap<>();
        jdbc.sql("select model_id, operation_id from masterdata.equipment_model_operation order by model_id, sort_order")
                .query((rs, i) -> modelOps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        Map<Long, List<Long>> linesOf = new HashMap<>();
        jdbc.sql("""
                        select distinct es.equipment_id, s.parent_id from masterdata.equipment_station es
                        join masterdata.plant_unit s on s.id = es.station_id where s.parent_id is not null""")
                .query((rs, i) -> linesOf.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        Map<Long, EquipmentOption> equipment = new LinkedHashMap<>();
        jdbc.sql("select id, code, name, model_id, status from masterdata.equipment where not deleted order by code")
                .query((rs, i) -> {
                    Long model = (Long) rs.getObject(4);
                    return new EquipmentOption(rs.getLong(1), rs.getString(2), rs.getString(3), model,
                            model == null ? List.of() : modelOps.getOrDefault(model, List.of()),
                            linesOf.getOrDefault(rs.getLong(1), List.of()), DataStatus.valueOf(rs.getString(5)));
                })
                .list().forEach(e -> equipment.put(e.id(), e));
        Map<Long, OperationRef> operations = new LinkedHashMap<>();
        jdbc.sql("select id, code, names::text, status from masterdata.operation where not deleted order by sort_order, code")
                .query((rs, i) -> new OperationRef(rs.getLong(1), rs.getString(2), json.readValue(rs.getString(3), NAMES),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(o -> operations.put(o.id(), o));
        Map<Long, Ref> lines = new LinkedHashMap<>();
        refs("""
                select id, code, name, status from masterdata.plant_unit where kind = 'LINE' and not deleted
                order by sort_order, code""").forEach(r -> lines.put(r.id(), r));
        Map<Long, Ref> materials = new HashMap<>();
        refs("select id, code, name, status from masterdata.material where not deleted")
                .forEach(r -> materials.put(r.id(), r));
        Map<Long, Ref> groups = new LinkedHashMap<>();
        refs("select id, code, name, status from masterdata.material_group where not deleted order by sort_order, code")
                .forEach(r -> groups.put(r.id(), r));
        return new Lookup(models, modelOps, equipment, operations, lines, materials, groups);
    }

    private List<Ref> refs(String sql) {
        return jdbc.sql(sql).query((rs, i) -> new Ref(rs.getLong(1), rs.getString(2), rs.getString(3),
                DataStatus.valueOf(rs.getString(4)))).list();
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
