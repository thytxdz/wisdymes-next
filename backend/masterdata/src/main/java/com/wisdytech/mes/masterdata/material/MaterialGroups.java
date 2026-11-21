package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 物料用到的物料组信息（只读；物料组表由 materialgroup 子包维护，同一个模块）。
 * 物料类型由物料组的顶层组带出（2026-11-17 决策）。
 */
@Component
class MaterialGroups {

    /** 一个物料组：编码、名称、状态，以及从顶层组继承来的物料类型（顶层组还没选类型时为 null）。 */
    record GroupRef(long id, String code, String name, DataStatus status, MaterialType type) {
    }

    private final JdbcClient jdbc;

    MaterialGroups(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<GroupRef> find(long id) {
        return jdbc.sql("""
                        with recursive up as (
                            select id, parent_id, material_type, 0 as depth from masterdata.material_group where id = :id
                            union all
                            select g.id, g.parent_id, g.material_type, up.depth + 1
                            from masterdata.material_group g join up on g.id = up.parent_id where up.depth < 100)
                        select g.id, g.code, g.name, g.status,
                               (select material_type from up where parent_id is null) as type
                        from masterdata.material_group g where g.id = :id and not g.deleted""")
                .param("id", id)
                .query((rs, n) -> new GroupRef(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                        DataStatus.valueOf(rs.getString("status")),
                        rs.getString("type") == null ? null : MaterialType.valueOf(rs.getString("type"))))
                .optional();
    }

    /** 物料组的编码和名称（列表显示用，不算物料类型）。 */
    Map<Long, GroupRef> names(Collection<Long> ids) {
        Map<Long, GroupRef> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        jdbc.sql("select id, code, name, status from masterdata.material_group where id in (:ids)")
                .param("ids", ids)
                .query((rs, n) -> new GroupRef(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                        DataStatus.valueOf(rs.getString("status")), null))
                .list().forEach(g -> result.put(g.id(), g));
        return result;
    }

    Optional<Long> idByCode(String code) {
        return jdbc.sql("select id from masterdata.material_group where code = :code and not deleted")
                .param("code", code).query(Long.class).optional();
    }

    /** 一个物料组和它全部下级的 ID（按物料组查询物料时，下级组的物料也算）。 */
    List<Long> subtree(long id) {
        return jdbc.sql("""
                        with recursive down as (
                            select id from masterdata.material_group where id = :id
                            union all
                            select g.id from masterdata.material_group g join down on g.parent_id = down.id)
                        select id from down""")
                .param("id", id).query(Long.class).list();
    }
}
