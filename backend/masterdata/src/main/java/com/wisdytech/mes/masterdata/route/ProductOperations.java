package com.wisdytech.mes.masterdata.route;

import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * "产出这个产品"的工序：BOM、工艺标准、配方选工序时用。
 * 段产出的产品：段上填了产出物料就是它；没填就顺着"下一段"往后找，最后一段产出流程所属的产品。
 * 从这些段拉出的 NG 分支里的工序也算。
 */
@Component
public class ProductOperations {

    private final JdbcClient jdbc;

    ProductOperations(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 一个工艺流程里产出这个产品的工序（按流程里的先后）。
     */
    public record OperationGroup(long routeId, String routeLabel, DataStatus routeStatus, List<Long> operationIds) {
    }

    /** 按流程分组：启用的流程在前，同一产品的按版本倒序。 */
    @Transactional(readOnly = true)
    public List<OperationGroup> groups(long materialId) {
        record RouteRow(long id, long productId, String label, DataStatus status) {
        }
        record BranchRow(long id, long routeId, String kind, Long output, Long next, Long target) {
        }
        List<RouteRow> routes = jdbc.sql("""
                        select r.id, r.product_id, m.code || '/' || r.revision, r.status
                        from masterdata.route r join masterdata.material m on m.id = r.product_id
                        where not r.deleted
                        order by case r.status when 'ACTIVE' then 0 when 'DRAFT' then 1 else 2 end, m.code,
                                 r.revision desc""")
                .query((rs, i) -> new RouteRow(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        DataStatus.valueOf(rs.getString(4))))
                .list();
        Map<Long, List<BranchRow>> branches = new HashMap<>();
        jdbc.sql("""
                        select id, route_id, kind, output_material_id, next_branch_id, target_operation_id
                        from masterdata.route_branch order by route_id, sort_order""")
                .query((rs, i) -> branches.computeIfAbsent(rs.getLong(2), k -> new ArrayList<>()).add(new BranchRow(
                        rs.getLong(1), rs.getLong(2), rs.getString(3), (Long) rs.getObject(4), (Long) rs.getObject(5),
                        (Long) rs.getObject(6))))
                .list();
        Map<Long, List<Long>> steps = new HashMap<>();
        jdbc.sql("select branch_id, operation_id from masterdata.route_step order by branch_id, seq")
                .query((rs, i) -> steps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();

        List<OperationGroup> result = new ArrayList<>();
        for (RouteRow route : routes) {
            List<BranchRow> all = branches.getOrDefault(route.id(), List.of());
            Map<Long, BranchRow> byId = new HashMap<>();
            Map<Long, Long> branchOfOperation = new HashMap<>();
            for (BranchRow b : all) {
                byId.put(b.id(), b);
                if ("SEGMENT".equals(b.kind())) {
                    steps.getOrDefault(b.id(), List.of()).forEach(op -> branchOfOperation.put(op, b.id()));
                }
            }
            List<Long> ops = new ArrayList<>();
            for (BranchRow b : all) {
                BranchRow segment = "NG".equals(b.kind())
                        ? Optional.ofNullable(b.target()).map(branchOfOperation::get).map(byId::get).orElse(null) : b;
                if (segment == null) {
                    continue;
                }
                Long product = null;
                Set<Long> visited = new HashSet<>();
                for (BranchRow s = segment; s != null && visited.add(s.id());
                     s = s.next() == null ? null : byId.get(s.next())) {
                    if (s.output() != null) {
                        product = s.output();
                        break;
                    }
                    if (s.next() == null) {
                        product = route.productId();
                    }
                }
                if (Objects.equals(product, materialId)) {
                    ops.addAll(steps.getOrDefault(b.id(), List.of()));
                }
            }
            if (!ops.isEmpty()) {
                result.add(new OperationGroup(route.id(), route.label(), route.status(),
                        List.copyOf(new LinkedHashSet<>(ops))));
            }
        }
        return result;
    }
}
