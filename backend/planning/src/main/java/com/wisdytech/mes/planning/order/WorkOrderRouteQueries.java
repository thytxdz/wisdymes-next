package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.planning.WorkOrderRoutes;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

/**
 * {@link WorkOrderRoutes} 的实现：只读查询工单的工艺流程快照。
 */
@Component
class WorkOrderRouteQueries implements WorkOrderRoutes {

    private static final TypeReference<List<Long>> IDS = new TypeReference<>() {
    };

    private final PlanningQueries q;
    private final JsonMapper json;

    WorkOrderRouteQueries(PlanningQueries q, JsonMapper json) {
        this.q = q;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkOrderRoute> route(long workOrderId) {
        Optional<WorkOrderRoute> head = q.jdbc().sql("""
                        select id, code, material_id, route_revision, bom_revision
                          from planning.work_order where id = :wo and not deleted""")
                .param("wo", workOrderId)
                .query((rs, i) -> new WorkOrderRoute(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), List.of()))
                .optional();
        if (head.isEmpty()) {
            return head;
        }
        List<RouteStep> steps = q.jdbc().sql("""
                        select s.id, s.work_order_id, s.segment_id, s.segment_kind, s.segment_no, s.next_segment_id,
                               s.seq, s.operation_id, s.operation_code, s.line_ids::text, s.max_refeeds
                        from planning.work_order_step s
                        where s.work_order_id = :wo order by s.segment_no, s.seq""")
                .param("wo", workOrderId)
                .query((rs, i) -> new RouteStep(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4),
                        rs.getInt(5), (Long) rs.getObject(6), rs.getInt(7), rs.getLong(8), rs.getString(9),
                        rs.getString(10) == null ? List.of() : json.readValue(rs.getString(10), IDS),
                        (Integer) rs.getObject(11)))
                .list();
        WorkOrderRoute h = head.get();
        return Optional.of(new WorkOrderRoute(h.workOrderId(), h.code(), h.materialId(), h.routeRevision(),
                h.bomRevision(), steps));
    }
}
