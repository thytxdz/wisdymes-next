package com.wisdytech.mes.masterdata.feeding;

import com.wisdytech.mes.masterdata.FeedingPointDirectory;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link FeedingPointDirectory} 的实现（2026-11-26）：只读查询上料点。
 */
@Component
class FeedingPointQueries implements FeedingPointDirectory {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private static final String SELECT = """
            select p.id, p.code, p.name, p.kind, p.status, p.operation_id, o.code, o.names::text, p.line_id,
                   p.equipment_id, p.template_id
            from masterdata.feeding_point p
            left join masterdata.operation o on o.id = p.operation_id
            where not p.deleted""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    FeedingPointQueries(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private record Raw(long id, String code, String name, String kind, DataStatus status, Long operationId,
                       String operationCode, String operationNames, Long lineId, Long equipmentId, Long templateId) {
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FeedingPoint> findByCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return views(jdbc.sql(SELECT + " and upper(p.code) = upper(:c)").param("c", code.strip())
                .query(this::raw).list()).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FeedingPoint> findById(long id) {
        return views(jdbc.sql(SELECT + " and p.id = :id").param("id", id).query(this::raw).list()).stream()
                .findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<FeedingPoint> forEquipment(long equipmentId) {
        return views(jdbc.sql(SELECT + """
                         and p.status = 'ACTIVE'
                         and (p.equipment_id = :e or exists (select 1 from masterdata.feeding_point_equipment pe
                              where pe.point_id = p.id and pe.equipment_id = :e))
                        order by p.code""")
                .param("e", equipmentId).query(this::raw).list());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean allows(long pointId, long materialId) {
        return jdbc.sql("""
                        with recursive point as (
                            select id, kind, template_id from masterdata.feeding_point where id = :p),
                        allowed as (
                            select a.material_id, a.material_group_id from masterdata.feeding_point_material a, point
                            where (point.kind = 'EQUIPMENT' and a.template_id = point.template_id)
                               or (point.kind = 'PUBLIC' and a.point_id = point.id)),
                        groups as (
                            select g.id, g.parent_id from masterdata.material_group g
                            join masterdata.material m on m.group_id = g.id where m.id = :m
                            union
                            select g.id, g.parent_id from masterdata.material_group g join groups on g.id = groups.parent_id)
                        select not exists (select 1 from allowed)
                            or exists (select 1 from allowed where material_id = :m)
                            or exists (select 1 from allowed where material_group_id in (select id from groups))""")
                .param("p", pointId).param("m", materialId).query(Boolean.class).single();
    }

    private Raw raw(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Raw(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                DataStatus.valueOf(rs.getString(5)), (Long) rs.getObject(6), rs.getString(7), rs.getString(8),
                (Long) rs.getObject(9), (Long) rs.getObject(10), (Long) rs.getObject(11));
    }

    private List<FeedingPoint> views(List<Raw> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(Raw::id).toList();
        Map<Long, List<EquipmentRef>> publicEquipment = new HashMap<>();
        jdbc.sql("""
                        select pe.point_id, e.id, e.code, e.name from masterdata.feeding_point_equipment pe
                        join masterdata.equipment e on e.id = pe.equipment_id and not e.deleted
                        where pe.point_id in (:ids) order by e.code""")
                .param("ids", ids)
                .query((rs, i) -> publicEquipment.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new EquipmentRef(rs.getLong(2), rs.getString(3), rs.getString(4))))
                .list();
        List<Long> equipmentIds = rows.stream().map(Raw::equipmentId).filter(java.util.Objects::nonNull).toList();
        Map<Long, EquipmentRef> ownEquipment = new HashMap<>();
        if (!equipmentIds.isEmpty()) {
            jdbc.sql("select id, code, name from masterdata.equipment where id in (:ids) and not deleted")
                    .param("ids", equipmentIds)
                    .query((rs, i) -> ownEquipment.put(rs.getLong(1),
                            new EquipmentRef(rs.getLong(1), rs.getString(2), rs.getString(3))))
                    .list();
        }
        Map<String, List<AllowedMaterial>> allowed = new HashMap<>();
        jdbc.sql("""
                        select a.template_id, a.point_id, m.id, m.code, m.name, g.id, g.code, g.name
                        from masterdata.feeding_point_material a
                        left join masterdata.material m on m.id = a.material_id
                        left join masterdata.material_group g on g.id = a.material_group_id
                        where a.point_id in (:ids)
                           or a.template_id in (select template_id from masterdata.feeding_point where id in (:ids))
                        order by a.sort_order""")
                .param("ids", ids)
                .query((rs, i) -> {
                    Long template = (Long) rs.getObject(1);
                    String key = template != null ? "t" + template : "p" + rs.getLong(2);
                    return allowed.computeIfAbsent(key, k -> new ArrayList<>()).add(new AllowedMaterial(
                            (Long) rs.getObject(3), rs.getString(4), rs.getString(5), (Long) rs.getObject(6),
                            rs.getString(7), rs.getString(8)));
                })
                .list();
        return rows.stream().map(r -> {
            boolean equipmentKind = "EQUIPMENT".equals(r.kind());
            List<EquipmentRef> equipment = equipmentKind
                    ? (r.equipmentId() != null && ownEquipment.containsKey(r.equipmentId())
                    ? List.of(ownEquipment.get(r.equipmentId())) : List.of())
                    : publicEquipment.getOrDefault(r.id(), List.of());
            List<AllowedMaterial> list = equipmentKind
                    ? (r.templateId() == null ? List.of() : allowed.getOrDefault("t" + r.templateId(), List.of()))
                    : allowed.getOrDefault("p" + r.id(), List.of());
            return new FeedingPoint(r.id(), r.code(), r.name(), r.kind(), r.status(), r.operationId(),
                    r.operationCode(), names(r.operationNames()), equipmentKind ? null : r.lineId(), equipment, list);
        }).toList();
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }
}
