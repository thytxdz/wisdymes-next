package com.wisdytech.mes.masterdata.operation;

import com.wisdytech.mes.masterdata.OperationCatalog;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@link OperationCatalog} 的实现：只读查询工序、NG 代码、人工录入的结果参数。
 */
@Component
class OperationCatalogQueries implements OperationCatalog {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    OperationCatalogQueries(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OperationRule> all() {
        Map<Long, Set<String>> ng = new HashMap<>();
        jdbc.sql("select operation_id, code from masterdata.operation_ng")
                .query((rs, i) -> ng.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getString(2)))
                .list();
        return jdbc.sql("select id, code, status, coding_point from masterdata.operation where not deleted order by code")
                .query((rs, i) -> new OperationRule(rs.getLong(1), rs.getString(2), DataStatus.valueOf(rs.getString(3)),
                        rs.getBoolean(4), Set.copyOf(ng.getOrDefault(rs.getLong(1), Set.of()))))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OperationSheet> sheet(long operationId) {
        Optional<OperationSheet> head = jdbc.sql("""
                        select id, code, names::text from masterdata.operation where id = :id and not deleted""")
                .param("id", operationId)
                .query((rs, i) -> new OperationSheet(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        List.of(), List.of()))
                .optional();
        if (head.isEmpty()) {
            return head;
        }
        List<NgCode> ng = jdbc.sql("""
                        select code, names::text from masterdata.operation_ng where operation_id = :id
                        order by sort_order, code""")
                .param("id", operationId)
                .query((rs, i) -> new NgCode(rs.getString(1), names(rs.getString(2))))
                .list();
        List<ResultParam> params = jdbc.sql("""
                        select code, names::text, data_type, unit, decimals, required from masterdata.operation_param
                        where operation_id = :id and param_type = 'PRODUCT_RESULT'
                          and (source is null or source = 'MANUAL')
                        order by sort_order, code""")
                .param("id", operationId)
                .query((rs, i) -> new ResultParam(rs.getString(1), names(rs.getString(2)), rs.getString(3),
                        rs.getString(4), (Integer) rs.getObject(5), rs.getBoolean(6)))
                .list();
        OperationSheet h = head.get();
        return Optional.of(new OperationSheet(h.id(), h.code(), h.names(), ng, params));
    }

    @Override
    @Transactional(readOnly = true)
    public List<OperationRef> refs() {
        return jdbc.sql("select id, code, names::text, status from masterdata.operation where not deleted order by code")
                .query((rs, i) -> new OperationRef(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        DataStatus.valueOf(rs.getString(4))))
                .list();
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }
}
