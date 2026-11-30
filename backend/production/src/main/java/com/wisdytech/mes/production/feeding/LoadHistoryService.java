package com.wisdytech.mes.production.feeding;

import com.wisdytech.mes.production.MaterialLoadHistory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 上料时间窗查询（2026-11-29，追溯用）。只读 {@code production.material_load}。
 */
@Service
class LoadHistoryService implements MaterialLoadHistory {

    private static final String COLUMNS = """
            id, point_code, equipment_ids::text, lot_id, lot_no, material_id, loaded_qty, consumed_qty,
            loaded_by, loaded_at, unloaded_at""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    LoadHistoryService(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public List<LoadWindow> loadsOnEquipment(Collection<Long> equipmentIds, OffsetDateTime from, OffsetDateTime to) {
        if (equipmentIds.isEmpty()) {
            return List.of();
        }
        // equipment_ids 是 jsonb 文本数组（上料时写入），用 jsonb_exists_any 判断有没有交集（不用 ?| 运算符，问号会被当成 JDBC 占位符）
        String[] ids = equipmentIds.stream().map(String::valueOf).toArray(String[]::new);
        return jdbc.sql("select " + COLUMNS + """
                         from production.material_load
                        where jsonb_exists_any(equipment_ids, :ids)
                          and loaded_at < :to and (unloaded_at is null or unloaded_at > :from)
                        order by loaded_at""")
                .param("ids", ids)
                .param("from", from)
                .param("to", to)
                .query(this::map).list();
    }

    @Override
    public List<LoadWindow> loadsOfLot(String lotNo) {
        return jdbc.sql("select " + COLUMNS + " from production.material_load where lot_no = :lot order by loaded_at")
                .param("lot", lotNo)
                .query(this::map).list();
    }

    private LoadWindow map(ResultSet rs, int i) throws SQLException {
        List<Long> eq = new ArrayList<>();
        JsonNode arr = json.readTree(rs.getString(3));
        arr.forEach(n -> eq.add(n.asLong()));
        return new LoadWindow(rs.getLong(1), rs.getString(2), eq, rs.getLong(4), rs.getString(5), rs.getLong(6),
                rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getString(9), rs.getObject(10, OffsetDateTime.class),
                rs.getObject(11, OffsetDateTime.class));
    }
}
