package com.wisdytech.mes.masterdata.process;

import io.swagger.v3.oas.annotations.media.Schema;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 工艺标准和配方引用的数据（物料、工序、工序参数、设备型号），以及两边共用的小工具。
 */
@Component
class ProcessRefs {

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ProcessRefs(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    record MaterialRef(long id, String code, String name, String spec, String type, DataStatus status) {
    }

    @Schema(name = "ProcessOperationRef")
    record OperationRef(long id, String code, Map<String, String> names, DataStatus status) {
    }

    /**
     * @param paramType   PRODUCT 产品特性、PROCESS 过程特性、SETTING 设备设定
     * @param dataType    NUMBER、TEXT、BOOLEAN
     * @param collectMode PER_UNIT 按产品、SAMPLED 连续测 / 按时间采样（设备设定没有）
     * @param settingCode 过程特性对应的设定参数编码
     * @param special     特殊特性
     */
    record ParamRef(long id, long operationId, String paramType, String code, Map<String, String> names,
                    String dataType, String unit, Integer decimals, boolean judge, String collectMode,
                    String settingCode, boolean special, int sortOrder) {

        boolean number() {
            return "NUMBER".equals(dataType);
        }

        /** 产品特性：放工艺标准 */
        boolean product() {
            return "PRODUCT".equals(paramType);
        }

        boolean process() {
            return "PROCESS".equals(paramType);
        }

        boolean setting() {
            return "SETTING".equals(paramType);
        }

        /** 过程特性和设备设定：放配方 */
        boolean forRecipe() {
            return "PROCESS".equals(paramType) || "SETTING".equals(paramType);
        }
    }

    /** @param supplierName 设备厂家；@param operationIds 型号能做的工序 */
    record ModelRef(long id, String code, String name, String supplierName, List<Long> operationIds,
                    DataStatus status) {
    }

    /** 产品和物料（未删除的） */
    Map<Long, MaterialRef> materials() {
        Map<Long, MaterialRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select id, code, name, spec, material_type, status from masterdata.material
                        where material_type in ('PRODUCT', 'PURCHASED') and not deleted order by code""")
                .query((rs, i) -> new MaterialRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), DataStatus.valueOf(rs.getString(6))))
                .list().forEach(m -> result.put(m.id(), m));
        return result;
    }

    Map<Long, OperationRef> operations() {
        Map<Long, OperationRef> result = new LinkedHashMap<>();
        jdbc.sql("select id, code, names::text, status from masterdata.operation where not deleted order by sort_order, code")
                .query((rs, i) -> new OperationRef(rs.getLong(1), rs.getString(2), names(rs.getString(3)),
                        DataStatus.valueOf(rs.getString(4))))
                .list().forEach(o -> result.put(o.id(), o));
        return result;
    }

    Map<Long, ParamRef> params() {
        Map<Long, ParamRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select p.id, p.operation_id, p.param_type, p.code, p.names::text, p.data_type, p.unit,
                               p.decimals, p.judge, p.collect_mode, p.setting_code, p.special, p.sort_order
                        from masterdata.operation_param p join masterdata.operation o on o.id = p.operation_id
                        where not o.deleted
                        order by p.operation_id, p.param_type, p.sort_order, p.code""")
                .query((rs, i) -> new ParamRef(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        names(rs.getString(5)), rs.getString(6), rs.getString(7), (Integer) rs.getObject(8),
                        rs.getBoolean(9), rs.getString(10), rs.getString(11), rs.getBoolean(12), rs.getInt(13)))
                .list().forEach(p -> result.put(p.id(), p));
        return result;
    }

    Map<Long, ModelRef> models() {
        Map<Long, List<Long>> operations = new HashMap<>();
        jdbc.sql("select model_id, operation_id from masterdata.equipment_model_operation order by model_id, sort_order")
                .query((rs, i) -> operations.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                        .add(rs.getLong(2)))
                .list();
        Map<Long, ModelRef> result = new LinkedHashMap<>();
        jdbc.sql("""
                        select m.id, m.code, m.name, s.name, m.status from masterdata.equipment_model m
                        left join masterdata.supplier s on s.id = m.supplier_id
                        where not m.deleted order by m.code""")
                .query((rs, i) -> new ModelRef(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        operations.getOrDefault(rs.getLong(1), List.of()), DataStatus.valueOf(rs.getString(5))))
                .list().forEach(m -> result.put(m.id(), m));
        return result;
    }

    /**
     * 产品当前使用的工艺标准里标为特殊特性的参数；产品还没有当前使用的工艺标准时为空。
     * 当前使用 = 已启用、生效日期不晚于今天的版本里生效日期最晚、其次创建最晚的那个（和 currentIds 一致）。
     */
    Optional<List<Long>> currentStandardSpecials(long materialId) {
        List<Long> standard = jdbc.sql("""
                        select id from masterdata.process_standard
                        where material_id = :m and not deleted and status = 'ACTIVE' and effective_date <= current_date
                        order by effective_date desc, created_at desc, id desc limit 1""")
                .param("m", materialId).query(Long.class).list();
        if (standard.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql(
                        "select param_id from masterdata.process_standard_special where standard_id = :s order by param_id")
                .param("s", standard.getFirst()).query(Long.class).list());
    }

    private Map<String, String> names(String text) {
        return text == null ? Map.of() : json.readValue(text, NAMES);
    }

    // ---------- 共用的小工具 ----------

    /**
     * 生产时用的版本：每组（例如同一产品）里，已启用、生效日期不晚于今天的版本中，生效日期最晚、其次创建最晚的那个。
     */
    static <T> Set<Long> currentIds(Collection<T> all, Function<T, String> group, Function<T, DataStatus> status,
                                    Function<T, LocalDate> effective, Function<T, OffsetDateTime> created,
                                    Function<T, Long> id) {
        LocalDate today = LocalDate.now();
        Comparator<T> newer = Comparator.comparing(effective)
                .thenComparing(created, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(id);
        Map<String, T> best = new HashMap<>();
        for (T x : all) {
            LocalDate date = effective.apply(x);
            if (status.apply(x) != DataStatus.ACTIVE || date == null || date.isAfter(today)) {
                continue;
            }
            best.merge(group.apply(x), x, (a, b) -> newer.compare(a, b) >= 0 ? a : b);
        }
        Set<Long> ids = new HashSet<>();
        best.values().forEach(x -> ids.add(id.apply(x)));
        return ids;
    }

    /** 启用后不能改，要改就复制出新版本 */
    static void requireDraft(DataStatus status, String label) {
        if (status != DataStatus.DRAFT) {
            throw BusinessException.conflict("masterdata.process.notEditable", label);
        }
    }

    /** 下限 ≤ 标准值 ≤ 上限 */
    static boolean rangeValid(BigDecimal lower, BigDecimal target, BigDecimal upper) {
        return (lower == null || upper == null || lower.compareTo(upper) <= 0)
                && (target == null || lower == null || lower.compareTo(target) <= 0)
                && (target == null || upper == null || target.compareTo(upper) <= 0);
    }

    /** 数据库的 numeric 带着补齐的小数位（1.000000），返回前去掉 */
    static BigDecimal plain(BigDecimal value) {
        return value == null ? null : new BigDecimal(value.stripTrailingZeros().toPlainString());
    }

    static String blankToNull(String text) {
        return StringUtils.hasText(text) ? text.strip() : null;
    }

    static String operationLabel(OperationRef op) {
        return op == null ? "" : op.code();
    }
}
