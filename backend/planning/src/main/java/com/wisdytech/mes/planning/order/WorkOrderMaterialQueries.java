package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.planning.WorkOrderMaterials;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;

/**
 * {@link WorkOrderMaterials} 的实现：只读查询工单和 BOM 快照。
 */
@Component
class WorkOrderMaterialQueries implements WorkOrderMaterials {

    private static final String COLUMNS = "id, code, status, material_id, quantity, unit";

    private final JdbcClient jdbc;

    WorkOrderMaterialQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkOrderInfo> find(long workOrderId) {
        return jdbc.sql("select " + COLUMNS + " from planning.work_order where id = :id and not deleted")
                .param("id", workOrderId)
                .query((rs, i) -> new WorkOrderInfo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                        rs.getBigDecimal(5), rs.getString(6)))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkOrderInfo> searchOpen(String keyword, java.util.Collection<Long> lineIds, int limit) {
        String k = StringUtils.hasText(keyword) ? "%" + keyword.strip().toUpperCase() + "%" : null;
        String lines = lineIds == null ? "" : String.join(",", lineIds.stream().map(String::valueOf).toList());
        return jdbc.sql("select " + COLUMNS + " from planning.work_order wo"
                        + " where not deleted and status in ('RELEASED', 'IN_PROGRESS')"
                        + " and (cast(:k as text) is null or upper(code) like :k)"
                        + " and (cast(:lines as text) = '' or exists (select 1 from planning.work_order_step s"
                        + " where s.work_order_id = wo.id"
                        + " and jsonb_exists_any(s.line_ids, string_to_array(cast(:lines as text), ','))))"
                        + " order by code desc limit :n")
                .param("k", k).param("lines", lines).param("n", Math.max(1, Math.min(limit, 200)))
                .query((rs, i) -> new WorkOrderInfo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                        rs.getBigDecimal(5), rs.getString(6)))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MaterialNeed> needs(long workOrderId) {
        return jdbc.sql("""
                        select id, line_no, operation_id, operation_code, material_id, material_code, material_name,
                            required_quantity, unit
                        from planning.work_order_bom
                        where work_order_id = :w and child_work_order_id is null
                        order by line_no""")
                .param("w", workOrderId)
                .query((rs, i) -> new MaterialNeed(rs.getLong(1), rs.getInt(2), (Long) rs.getObject(3),
                        rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7), rs.getBigDecimal(8),
                        rs.getString(9)))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean consumes(long workOrderId, Long operationId, long materialId) {
        return jdbc.sql("""
                        select exists (select 1 from planning.work_order_bom b
                        where b.work_order_id = :w and b.child_work_order_id is null
                          and (cast(:op as bigint) is null or b.operation_id is null or b.operation_id = :op)
                          and (b.material_id = :m or exists (select 1 from jsonb_array_elements(b.alternates) a
                                where a ->> 'materialId' = cast(:m as text))))""")
                .param("w", workOrderId).param("op", operationId).param("m", materialId)
                .query(Boolean.class).single();
    }
}
