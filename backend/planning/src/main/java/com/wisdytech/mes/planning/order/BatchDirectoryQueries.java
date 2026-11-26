package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.planning.BatchDirectory;
import com.wisdytech.mes.planning.order.OrderDtos.BatchView;
import com.wisdytech.mes.planning.order.PlanningQueries.BatchRow;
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
import java.util.Optional;

/**
 * {@link BatchDirectory} 的实现：只读查询批次和它的工序计划。
 */
@Component
class BatchDirectoryQueries implements BatchDirectory {

    private static final TypeReference<List<Long>> IDS = new TypeReference<>() {
    };

    private final PlanningQueries q;
    private final JsonMapper json;

    BatchDirectoryQueries(PlanningQueries q, JsonMapper json) {
        this.q = q;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BatchSummary> find(long batchId) {
        return findAll(List.of(batchId)).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<BatchSummary> findAll(Collection<Long> batchIds) {
        if (batchIds == null || batchIds.isEmpty()) {
            return List.of();
        }
        List<BatchRow> rows = q.jdbc().sql("select " + PlanningQueries.BATCH_COLUMNS
                        + " from planning.batch b where not b.deleted and b.id in (:ids) order by b.code")
                .param("ids", List.copyOf(batchIds)).query(PlanningQueries::batchRow).list();
        return summaries(rows);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BatchSummary> searchOpen(String keyword, Collection<Long> operationIds, int limit) {
        StringBuilder where = new StringBuilder(" where not b.deleted and b.status in ('RELEASED', 'IN_PROGRESS')");
        Map<String, Object> params = new HashMap<>();
        if (StringUtils.hasText(keyword)) {
            where.append(" and lower(b.code) like :kw");
            params.put("kw", "%" + keyword.strip().toLowerCase() + "%");
        }
        if (operationIds != null && !operationIds.isEmpty()) {
            where.append(" and exists (select 1 from planning.batch_step_plan p"
                    + " join planning.work_order_step s on s.id = p.step_id"
                    + " where p.batch_id = b.id and s.operation_id in (:ops))");
            params.put("ops", List.copyOf(operationIds));
        }
        List<BatchRow> rows = q.jdbc().sql("select " + PlanningQueries.BATCH_COLUMNS + " from planning.batch b" + where
                        + " order by b.code limit :limit")
                .params(params).param("limit", Math.max(1, Math.min(limit, 200)))
                .query(PlanningQueries::batchRow).list();
        return summaries(rows);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<BatchStep>> steps(Collection<Long> batchIds) {
        Map<Long, List<BatchStep>> result = new LinkedHashMap<>();
        if (batchIds == null || batchIds.isEmpty()) {
            return result;
        }
        q.jdbc().sql("""
                        select p.batch_id, w.id, w.code, w.seq, s.segment_no, s.seq, s.operation_id, s.operation_code,
                               s.operation_names::text, s.line_ids::text
                        from planning.batch_step_plan p
                        join planning.work_order w on w.id = p.work_order_id
                        join planning.work_order_step s on s.id = p.step_id
                        where p.batch_id in (:ids)
                        order by p.batch_id, w.seq, s.segment_no, s.seq""")
                .param("ids", List.copyOf(batchIds))
                .query((rs, i) -> result.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new BatchStep(rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getInt(6),
                                rs.getLong(7), rs.getString(8), q.names(rs.getString(9)),
                                rs.getString(10) == null ? List.of() : json.readValue(rs.getString(10), IDS))))
                .list();
        return result;
    }

    private List<BatchSummary> summaries(List<BatchRow> rows) {
        List<BatchSummary> result = new ArrayList<>();
        for (BatchView v : q.batchViews(rows)) {
            result.add(new BatchSummary(v.id(), v.code(), BatchState.valueOf(v.status().name()), v.orderId(),
                    v.orderCode(), v.product() == null ? null : v.product().id(),
                    v.product() == null ? null : v.product().code(), v.product() == null ? null : v.product().name(),
                    v.quantity(), v.unit()));
        }
        return result;
    }
}
