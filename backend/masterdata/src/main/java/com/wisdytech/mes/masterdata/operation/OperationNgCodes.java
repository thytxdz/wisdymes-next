package com.wisdytech.mes.masterdata.operation;

import com.wisdytech.mes.masterdata.operation.OperationDtos.NgInput;
import com.wisdytech.mes.masterdata.operation.OperationDtos.NgView;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 工序的 NG 代码（2026-11-21 决策）：一道工序一套标准 NG 代码，各设备型号共用，随工序一起保存。
 * 带 {@code id} 的是改已有的，不带的是新增，请求里没有的删除；启用过的工序，已有 NG 代码的编码不能改
 * （设备和生产记录按编码上报）。
 */
@Component
class OperationNgCodes {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    OperationNgCodes(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    List<NgView> of(long operationId) {
        return jdbc.sql("""
                        select id, code, names::text, definition, handling, guide_document, remark
                        from masterdata.operation_ng where operation_id = :op order by sort_order, code""")
                .param("op", operationId)
                .query((rs, i) -> new NgView(rs.getLong(1), rs.getString(2), json.readValue(rs.getString(3), NAMES),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)))
                .list();
    }

    /** 每道工序有几个 NG 代码（列表用） */
    Map<Long, Integer> counts() {
        Map<Long, Integer> result = new HashMap<>();
        jdbc.sql("select operation_id, count(*) from masterdata.operation_ng group by 1")
                .query((rs, i) -> result.put(rs.getLong(1), rs.getInt(2))).list();
        return result;
    }

    /** 检查并保存；inputs 为空（null）表示不改 */
    void save(long operationId, List<NgInput> inputs, DataStatus status) {
        if (inputs == null) {
            return;
        }
        Map<Long, NgView> existing = of(operationId).stream()
                .collect(Collectors.toMap(NgView::id, n -> n, (a, b) -> a, LinkedHashMap::new));
        Set<String> codes = new HashSet<>();
        for (NgInput n : inputs) {
            String code = n.code().strip();
            if (!codes.add(code)) {
                throw new BusinessException("masterdata.operation.ngCodeDuplicated", code);
            }
            if (n.names().values().stream().noneMatch(StringUtils::hasText)) {
                throw new BusinessException("masterdata.operation.ngNameRequired", code);
            }
            if (n.id() != null) {
                NgView old = existing.get(n.id());
                if (old == null) {
                    throw BusinessException.notFound("masterdata.operation.ngNotFound", n.id());
                }
                if (!old.code().equals(code) && status != DataStatus.DRAFT) {
                    throw new BusinessException("masterdata.operation.ngLocked", old.code());
                }
            }
        }
        Set<Long> kept = inputs.stream().map(NgInput::id).filter(Objects::nonNull).collect(Collectors.toSet());
        for (Long id : existing.keySet()) {
            if (!kept.contains(id)) {
                jdbc.sql("delete from masterdata.operation_ng where id = :id").param("id", id).update();
            }
        }
        // 先把要改编码的挪开，避免和同一批里新用这个编码的撞上唯一索引
        for (NgInput n : inputs) {
            if (n.id() != null) {
                jdbc.sql("update masterdata.operation_ng set code = '~' || id where id = :id").param("id", n.id()).update();
            }
        }
        for (int i = 0; i < inputs.size(); i++) {
            NgInput n = inputs.get(i);
            Map<String, String> names = new LinkedHashMap<>();
            n.names().forEach((tag, name) -> {
                if (StringUtils.hasText(name)) {
                    names.put(tag, name.strip());
                }
            });
            var sql = n.id() == null
                    ? jdbc.sql("""
                            insert into masterdata.operation_ng (operation_id, code, names, definition, handling,
                                guide_document, sort_order, remark)
                            values (:op, :code, cast(:names as jsonb), :definition, :handling, :guide, :sort, :remark)""")
                    .param("op", operationId)
                    : jdbc.sql("""
                            update masterdata.operation_ng set code = :code, names = cast(:names as jsonb),
                                definition = :definition, handling = :handling, guide_document = :guide,
                                sort_order = :sort, remark = :remark
                            where id = :id""")
                    .param("id", n.id());
            sql.param("code", n.code().strip()).param("names", json.writeValueAsString(names))
                    .param("definition", text(n.definition())).param("handling", text(n.handling()))
                    .param("guide", text(n.guideDocument())).param("sort", (i + 1) * 10)
                    .param("remark", text(n.remark())).update();
        }
    }

    void removeAll(long operationId) {
        jdbc.sql("delete from masterdata.operation_ng where operation_id = :op").param("op", operationId).update();
    }

    private static String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
