package com.wisdytech.mes.masterdata.bom;

import com.wisdytech.mes.masterdata.ProductDefinitions;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link ProductDefinitions} 的实现：只读查询 BOM 和工艺流程，给计划管理下达订单用。
 */
@Component
class ProductDefinitionCatalog implements ProductDefinitions {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ProductDefinitionCatalog(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BomDefinition> currentBom(long materialId) {
        // 和 BomService 的"当前使用"口径一致：已启用、生效日期不晚于今天，取生效日期最晚、其次创建最晚的
        Optional<BomDefinition> header = jdbc.sql("""
                        select id, material_id, revision, base_quantity, base_unit from masterdata.bom
                        where material_id = :m and usage = 'STANDARD' and status = 'ACTIVE' and not deleted
                          and effective_date <= :today
                        order by effective_date desc, created_at desc, id desc limit 1""")
                .param("m", materialId).param("today", LocalDate.now())
                .query((rs, i) -> new BomDefinition(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        rs.getBigDecimal(4), rs.getString(5), List.of()))
                .optional();
        return header.map(h -> new BomDefinition(h.id(), h.materialId(), h.revision(), h.baseQuantity(),
                h.baseUnit(), lines(h.id())));
    }

    private List<BomLine> lines(long bomId) {
        Map<Long, List<BomAlternate>> alternates = new HashMap<>();
        jdbc.sql("""
                        select a.item_id, a.priority, a.material_id, m.code, a.quantity, a.unit, a.process_loss,
                               a.operational_loss, a.fixed_loss
                        from masterdata.bom_alternate a join masterdata.material m on m.id = a.material_id
                        where a.bom_id = :bom order by a.item_id, a.priority""")
                .param("bom", bomId)
                .query((rs, i) -> alternates.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new BomAlternate(rs.getInt(2), rs.getLong(3), rs.getString(4), rs.getBigDecimal(5),
                                rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9))))
                .list();
        return jdbc.sql("""
                        select i.id, i.line_no, i.operation_id, o.code, i.material_id, m.code, m.name, m.material_type,
                               i.quantity, i.unit, i.process_loss, i.operational_loss, i.fixed_loss, i.allow_mix
                        from masterdata.bom_item i
                        join masterdata.material m on m.id = i.material_id
                        left join masterdata.operation o on o.id = i.operation_id
                        where i.bom_id = :bom order by i.line_no""")
                .param("bom", bomId)
                .query((rs, i) -> {
                    BigDecimal quantity = rs.getBigDecimal(9);
                    BigDecimal processLoss = rs.getBigDecimal(11);
                    BigDecimal operationalLoss = rs.getBigDecimal(12);
                    return new BomLine(rs.getInt(2), (Long) rs.getObject(3), rs.getString(4), rs.getLong(5),
                            rs.getString(6), rs.getString(7), rs.getString(8), quantity, rs.getString(10),
                            processLoss, operationalLoss, rs.getBigDecimal(13),
                            BomService.standard(quantity, processLoss, operationalLoss), rs.getBoolean(14),
                            alternates.getOrDefault(rs.getLong(1), List.of()));
                })
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RouteSummary> activeRoutes(long productId) {
        return jdbc.sql("""
                        select id, product_id, revision, names::text, status from masterdata.route
                        where product_id = :p and status = 'ACTIVE' and not deleted order by revision desc""")
                .param("p", productId)
                .query((rs, i) -> new RouteSummary(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        names(rs.getString(4)), DataStatus.valueOf(rs.getString(5))))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RouteDefinition> route(long routeId) {
        Optional<RouteSummary> header = jdbc.sql("""
                        select id, product_id, revision, names::text, status from masterdata.route
                        where id = :id and not deleted""")
                .param("id", routeId)
                .query((rs, i) -> new RouteSummary(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        names(rs.getString(4)), DataStatus.valueOf(rs.getString(5))))
                .optional();
        if (header.isEmpty()) {
            return Optional.empty();
        }
        Map<Long, List<Long>> lines = new HashMap<>();
        jdbc.sql("""
                        select l.branch_id, l.line_id from masterdata.route_line l
                        join masterdata.plant_unit p on p.id = l.line_id
                        where l.route_id = :id order by p.sort_order, p.code""")
                .param("id", routeId)
                .query((rs, i) -> lines.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)))
                .list();
        Map<Long, List<RouteStep>> steps = new HashMap<>();
        jdbc.sql("""
                        select s.branch_id, s.operation_id, o.code, o.names::text, s.seq, s.yield_percent, s.wip_unit,
                               s.semi_unit, s.semi_factor, s.finished_unit, s.finished_factor, s.max_refeeds
                        from masterdata.route_step s join masterdata.operation o on o.id = s.operation_id
                        where s.route_id = :id order by s.branch_id, s.seq""")
                .param("id", routeId)
                .query((rs, i) -> steps.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(new RouteStep(rs.getLong(2), rs.getString(3), names(rs.getString(4)), rs.getInt(5),
                                rs.getBigDecimal(6), rs.getString(7), rs.getString(8), rs.getBigDecimal(9),
                                rs.getString(10), rs.getBigDecimal(11), (Integer) rs.getObject(12))))
                .list();
        Map<Long, RouteSegment> segments = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, kind, sort_order, next_branch_id, output_material_id from masterdata.route_branch
                        where route_id = :id order by sort_order, id""")
                .param("id", routeId)
                .query((rs, i) -> {
                    long id = rs.getLong(1);
                    return new RouteSegment(id, rs.getString(2), rs.getInt(3), (Long) rs.getObject(4),
                            (Long) rs.getObject(5), lines.getOrDefault(id, List.of()),
                            steps.getOrDefault(id, List.of()));
                })
                .list().forEach(s -> segments.put(s.id(), s));
        RouteSummary h = header.get();
        return Optional.of(new RouteDefinition(h.id(), h.productId(), h.revision(), h.names(), h.status(),
                new ArrayList<>(segments.values())));
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }
}
