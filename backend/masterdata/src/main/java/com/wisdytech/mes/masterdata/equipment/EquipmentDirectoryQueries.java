package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.masterdata.EquipmentDirectory;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link EquipmentDirectory} 的实现：只读查询设备和它挂的工位（工位的上级是产线）。
 */
@Component
class EquipmentDirectoryQueries implements EquipmentDirectory {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    EquipmentDirectoryQueries(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentPlacement> searchActive(Long lineId, Long operationId, String keyword) {
        StringBuilder where = new StringBuilder(" where not e.deleted and e.status = 'ACTIVE'");
        Map<String, Object> params = new HashMap<>();
        if (lineId != null || operationId != null) {
            where.append(" and exists (select 1 from masterdata.equipment_station es"
                    + " join masterdata.plant_unit s on s.id = es.station_id and not s.deleted"
                    + " where es.equipment_id = e.id");
            if (lineId != null) {
                where.append(" and s.parent_id = :line");
                params.put("line", lineId);
            }
            if (operationId != null) {
                where.append(" and s.operation_id = :op");
                params.put("op", operationId);
            }
            where.append(")");
        }
        if (StringUtils.hasText(keyword)) {
            where.append(" and (lower(e.code) like :kw or lower(coalesce(e.name, '')) like :kw)");
            params.put("kw", "%" + keyword.strip().toLowerCase() + "%");
        }
        return load(where.toString(), params);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentPlacement> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return load(" where not e.deleted and e.id in (:ids)", Map.of("ids", List.copyOf(ids)));
    }

    private List<EquipmentPlacement> load(String where, Map<String, Object> params) {
        Map<Long, EquipmentPlacement> equipment = new LinkedHashMap<>();
        jdbc.sql("select e.id, e.code, e.name, e.status from masterdata.equipment e" + where + " order by e.code")
                .params(params)
                .query((rs, i) -> new EquipmentPlacement(rs.getLong(1), rs.getString(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4)), new ArrayList<>()))
                .list().forEach(e -> equipment.put(e.id(), e));
        if (equipment.isEmpty()) {
            return List.of();
        }
        jdbc.sql("""
                        select es.equipment_id, s.id, s.code, l.id, l.code, l.name, o.id, o.code, o.names::text
                        from masterdata.equipment_station es
                        join masterdata.plant_unit s on s.id = es.station_id and not s.deleted
                        join masterdata.plant_unit l on l.id = s.parent_id
                        left join masterdata.operation o on o.id = s.operation_id and not o.deleted
                        where es.equipment_id in (:ids)
                        order by l.code, s.sort_order, s.code""")
                .param("ids", List.copyOf(equipment.keySet()))
                .query((rs, i) -> {
                    equipment.get(rs.getLong(1)).placements().add(new Placement(rs.getLong(2), rs.getString(3),
                            rs.getLong(4), rs.getString(5), rs.getString(6), (Long) rs.getObject(7),
                            rs.getString(8), rs.getString(9) == null ? Map.of() : json.readValue(rs.getString(9), NAMES)));
                    return null;
                })
                .list();
        return equipment.values().stream()
                .map(e -> new EquipmentPlacement(e.id(), e.code(), e.name(), e.status(), List.copyOf(e.placements())))
                .toList();
    }
}
