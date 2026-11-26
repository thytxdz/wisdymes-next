package com.wisdytech.mes.planning.plan;

import com.wisdytech.mes.masterdata.MaterialCatalog;
import com.wisdytech.mes.masterdata.MaterialInfo;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanInput;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanItemInput;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanItemView;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanOption;
import com.wisdytech.mes.planning.plan.PlanDtos.PlanView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产计划的业务规则（2026-11-24 决策）：
 * <ul>
 *   <li>月度 / 季度计划，没有状态，可以随时调整；不直接生产，只用来汇总"订单下了多少"；</li>
 *   <li>一个计划里同一个产品只出现一次；订单合计可以超过计划，只显示差额；</li>
 *   <li>有订单挂着的计划不能删除。</li>
 * </ul>
 */
@Service
class PlanService {

    static final String ENTITY = "planning.plan";

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final MaterialCatalog materials;

    PlanService(JdbcClient jdbc, AuditLog audit, MaterialCatalog materials) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.materials = materials;
    }

    private record Header(long id, String code, String name, LocalDate start, LocalDate end, String remark,
                          int version) {
    }

    @Transactional(readOnly = true)
    List<PlanView> list(String keyword, LocalDate date) {
        String like = StringUtils.hasText(keyword) ? "%" + keyword.strip().toLowerCase() + "%" : null;
        List<Header> headers = jdbc.sql("""
                        select id, code, name, start_date, end_date, remark, version from planning.plan
                        where not deleted
                          and (cast(:like as varchar) is null or lower(code) like :like or lower(name) like :like)
                          and (cast(:day as date) is null or (start_date <= :day and end_date >= :day))
                        order by start_date desc, code""")
                .param("like", like).param("day", date)
                .query((rs, i) -> new Header(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class), rs.getString(6),
                        rs.getInt(7)))
                .list();
        return views(headers);
    }

    @Transactional(readOnly = true)
    PlanView get(long id) {
        return views(List.of(header(id))).getFirst();
    }

    @Transactional(readOnly = true)
    List<PlanOption> options() {
        return jdbc.sql("""
                        select id, code, name from planning.plan where not deleted
                        order by start_date desc, code limit 200""")
                .query((rs, i) -> new PlanOption(rs.getLong(1), rs.getString(2), rs.getString(3))).list();
    }

    private Header header(long id) {
        return jdbc.sql("""
                        select id, code, name, start_date, end_date, remark, version from planning.plan
                        where id = :id and not deleted""")
                .param("id", id)
                .query((rs, i) -> new Header(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class), rs.getString(6),
                        rs.getInt(7)))
                .optional()
                .orElseThrow(() -> BusinessException.notFound("planning.plan.notFound", String.valueOf(id)));
    }

    private List<PlanView> views(List<Header> headers) {
        if (headers.isEmpty()) {
            return List.of();
        }
        Set<Long> ids = new HashSet<>();
        headers.forEach(h -> ids.add(h.id()));
        // 订单数量（草稿不算）和订单个数
        Map<String, BigDecimal> ordered = new HashMap<>();
        Map<Long, Integer> orderCounts = new HashMap<>();
        jdbc.sql("""
                        select plan_id, product_id, sum(quantity) filter (where status <> 'DRAFT'), count(*)
                        from planning.production_order
                        where plan_id in (:ids) and not deleted group by plan_id, product_id""")
                .param("ids", ids)
                .query((rs, i) -> {
                    long plan = rs.getLong(1);
                    BigDecimal sum = rs.getBigDecimal(3);
                    ordered.put(plan + ":" + rs.getLong(2), sum == null ? BigDecimal.ZERO : sum);
                    orderCounts.merge(plan, rs.getInt(4), Integer::sum);
                    return null;
                })
                .list();
        Map<Long, List<PlanItemView>> items = new HashMap<>();
        Map<Long, MaterialInfo> cache = new HashMap<>();
        jdbc.sql("""
                        select id, plan_id, product_id, quantity, remark from planning.plan_item
                        where plan_id in (:ids) order by plan_id, line_no""")
                .param("ids", ids)
                .query((rs, i) -> {
                    long productId = rs.getLong(3);
                    MaterialInfo m = cache.computeIfAbsent(productId, k -> materials.findById(k).orElse(null));
                    BigDecimal quantity = rs.getBigDecimal(4);
                    BigDecimal done = ordered.getOrDefault(rs.getLong(2) + ":" + productId, BigDecimal.ZERO);
                    items.computeIfAbsent(rs.getLong(2), k -> new ArrayList<>())
                            .add(new PlanItemView(rs.getLong(1), productId, m == null ? null : m.code(),
                                    m == null ? null : m.name(), m == null ? null : m.unit(), quantity, done,
                                    quantity.subtract(done), rs.getString(5)));
                    return null;
                })
                .list();
        return headers.stream()
                .map(h -> new PlanView(h.id(), h.code(), h.name(), h.start(), h.end(), h.remark(),
                        items.getOrDefault(h.id(), List.of()), orderCounts.getOrDefault(h.id(), 0), h.version()))
                .toList();
    }

    @Transactional
    PlanView create(PlanInput input) {
        check(input, null);
        long id = jdbc.sql("""
                        insert into planning.plan (code, name, start_date, end_date, remark, created_by, created_at,
                            updated_by, updated_at)
                        values (:code, :name, :start, :end, :remark, :u, now(), :u, now()) returning id""")
                .param("code", input.code().strip()).param("name", input.name().strip())
                .param("start", input.startDate()).param("end", input.endDate()).param("remark", blank(input.remark()))
                .param("u", CurrentUser.username())
                .query(Long.class).single();
        saveItems(id, input.items());
        PlanView after = get(id);
        audit.record(ENTITY, id, AuditLog.CREATE, after.code(), Map.of("after", after));
        return after;
    }

    @Transactional
    PlanView update(long id, PlanInput input) {
        PlanView before = get(id);
        if (input.version() == null || input.version() != before.version()) {
            throw BusinessException.staleVersion();
        }
        check(input, id);
        int updated = jdbc.sql("""
                        update planning.plan set code = :code, name = :name, start_date = :start, end_date = :end,
                            remark = :remark, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v and not deleted""")
                .param("code", input.code().strip()).param("name", input.name().strip())
                .param("start", input.startDate()).param("end", input.endDate()).param("remark", blank(input.remark()))
                .param("u", CurrentUser.username()).param("id", id).param("v", before.version())
                .update();
        if (updated == 0) {
            throw BusinessException.staleVersion();
        }
        jdbc.sql("delete from planning.plan_item where plan_id = :id").param("id", id).update();
        saveItems(id, input.items());
        PlanView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        PlanView before = get(id);
        if (before.orderCount() > 0) {
            throw BusinessException.conflict("planning.plan.hasOrders", before.code(), before.orderCount());
        }
        jdbc.sql("update planning.plan set deleted = true, updated_by = :u, updated_at = now() where id = :id")
                .param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.DELETE, before.code(), Map.of("before", before));
    }

    private void check(PlanInput input, Long selfId) {
        if (input.endDate().isBefore(input.startDate())) {
            throw new BusinessException("planning.plan.datesInvalid");
        }
        boolean duplicated = jdbc.sql("""
                        select count(*) from planning.plan
                        where lower(code) = lower(:code) and not deleted and id <> coalesce(:self, -1)""")
                .param("code", input.code().strip()).param("self", selfId)
                .query(Integer.class).single() > 0;
        if (duplicated) {
            throw BusinessException.conflict("planning.plan.codeDuplicated", input.code().strip());
        }
        Set<Long> seen = new HashSet<>();
        for (PlanItemInput item : input.items()) {
            if (!seen.add(item.productId())) {
                throw new BusinessException("planning.plan.productDuplicated", productCode(item.productId()));
            }
            MaterialInfo m = materials.findById(item.productId())
                    .orElseThrow(() -> BusinessException.notFound("planning.productNotFound",
                            String.valueOf(item.productId())));
            if (!"PRODUCT".equals(m.type())) {
                throw new BusinessException("planning.notProduct", m.code());
            }
        }
    }

    private String productCode(long id) {
        return materials.findById(id).map(MaterialInfo::code).orElse(String.valueOf(id));
    }

    private void saveItems(long planId, List<PlanItemInput> items) {
        for (int i = 0; i < items.size(); i++) {
            PlanItemInput item = items.get(i);
            jdbc.sql("""
                            insert into planning.plan_item (plan_id, line_no, product_id, quantity, remark)
                            values (:plan, :line, :product, :qty, :remark)""")
                    .param("plan", planId).param("line", i + 1).param("product", item.productId())
                    .param("qty", item.quantity()).param("remark", blank(item.remark()))
                    .update();
        }
    }

    private static String blank(String s) {
        return StringUtils.hasText(s) ? s.strip() : null;
    }
}
