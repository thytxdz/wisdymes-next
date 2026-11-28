package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.planning.ProductionActivity;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 计划管理 {@link ProductionActivity} 端口的生产执行实现（2026-11-25）：
 * <ul>
 *   <li>撤回订单、工单、批次前：有在制品就不能撤回；</li>
 *   <li>批次完工前：还有没做完的在制品（等下一道、进站中、NG 等处置）就不能完工；已报废的不算（2026-11-26）；</li>
 *   <li>工单的合格产出 = 本工单流程做完（DONE）的在制品个数。</li>
 * </ul>
 */
@Component
class ExecutionActivity implements ProductionActivity {

    private final JdbcClient jdbc;
    private final MessageSource messages;

    ExecutionActivity(JdbcClient jdbc, MessageSource messages) {
        this.jdbc = jdbc;
        this.messages = messages;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> releasedActivities(List<Long> workOrderIds, List<Long> batchIds) {
        List<Long> wo = workOrderIds == null || workOrderIds.isEmpty() ? List.of(-1L) : workOrderIds;
        List<Long> batches = batchIds == null || batchIds.isEmpty() ? List.of(-1L) : batchIds;
        long units = jdbc.sql("""
                        select count(*) from execution.unit
                        where work_order_id in (:wo) or batch_id in (:batches)""")
                .params(Map.of("wo", wo, "batches", batches)).query(Long.class).single();
        return units == 0 ? List.of() : List.of(text("execution.activity.units", units));
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> openItems(long batchId) {
        List<String> items = new ArrayList<>();
        jdbc.sql("""
                        select state, count(*) from execution.unit
                        where batch_id = :b and state not in ('DONE', 'SCRAPPED') group by state order by state""")
                .param("b", batchId)
                .query((rs, i) -> items.add(text("execution.activity.open." + rs.getString(1), rs.getLong(2))))
                .list();
        return items;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal goodQuantity(long workOrderId, Long batchId) {
        long done = jdbc.sql("""
                        select count(*) from execution.unit
                        where work_order_id = :wo and state = 'DONE' and (cast(:b as bigint) is null or batch_id = :b)""")
                .param("wo", workOrderId).param("b", batchId).query(Long.class).single();
        return BigDecimal.valueOf(done);
    }

    private String text(String key, Object... args) {
        return messages.getMessage(key, args, LocaleContextHolder.getLocale());
    }
}
