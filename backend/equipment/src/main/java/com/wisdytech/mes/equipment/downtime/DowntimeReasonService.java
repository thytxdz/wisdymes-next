package com.wisdytech.mes.equipment.downtime;

import com.wisdytech.mes.equipment.downtime.DowntimeDtos.Category;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonSave;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonStatus;
import com.wisdytech.mes.equipment.downtime.DowntimeDtos.ReasonView;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 停机原因（2026-11-29）：全厂统一的两级分类。大类系统固定（决定 OEE 怎么算），原因客户维护。
 * <ul>
 *   <li>原因只能停用不能删除（停机记录在引用）；停用后不能再选，历史照常显示；</li>
 *   <li>系统原因（短停、计划停机）自动归类要用：可以改名称和排序，不能改编码、大类，不能停用；</li>
 *   <li>名称按语言分别存，显示时取当前语言，没有就取任意一种。</li>
 * </ul>
 */
@Service
public class DowntimeReasonService {

    static final String ENTITY = "equipment.downtimeReason";
    /** 系统原因的编码 */
    static final String MINOR_STOP = "MINOR_STOP";
    static final String PLANNED = "PLANNED";

    private static final TypeReference<Map<String, String>> NAMES = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final AuditLog audit;

    DowntimeReasonService(JdbcClient jdbc, JsonMapper json, AuditLog audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
    }

    /** 原因的最少信息（停机服务用） */
    record Reason(long id, String code, Category category, ReasonStatus status, Map<String, String> names) {
    }

    private Reason row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Reason(rs.getLong(1), rs.getString(2), Category.valueOf(rs.getString(3)),
                ReasonStatus.valueOf(rs.getString(4)), json.readValue(rs.getString(5), NAMES));
    }

    @Transactional(readOnly = true)
    List<ReasonView> list(Boolean activeOnly) {
        return jdbc.sql("""
                        select id, code, names::text, category, system, sort_order, status, version
                        from equipment.downtime_reason
                        where (not :active or status = 'ACTIVE')
                        order by sort_order, code""")
                .param("active", Boolean.TRUE.equals(activeOnly))
                .query((rs, i) -> {
                    Map<String, String> names = json.readValue(rs.getString(3), NAMES);
                    return new ReasonView(rs.getLong(1), rs.getString(2), names, localName(names),
                            Category.valueOf(rs.getString(4)), rs.getBoolean(5), rs.getInt(6),
                            ReasonStatus.valueOf(rs.getString(7)), rs.getInt(8));
                })
                .list();
    }

    Optional<Reason> find(long id) {
        return jdbc.sql("select id, code, category, status, names::text from equipment.downtime_reason where id = :id")
                .param("id", id).query(this::row).optional();
    }

    Reason byCode(String code) {
        return jdbc.sql("select id, code, category, status, names::text from equipment.downtime_reason where code = :c")
                .param("c", code).query(this::row).single();
    }

    /** 当前语言的名称；没有就取第一个不为空的 */
    static String localName(Map<String, String> names) {
        if (names == null || names.isEmpty()) {
            return null;
        }
        String tag = LocaleContextHolder.getLocale().toLanguageTag();
        String exact = names.get(tag);
        if (StringUtils.hasText(exact)) {
            return exact;
        }
        String lang = LocaleContextHolder.getLocale().getLanguage();
        return names.entrySet().stream().filter(e -> e.getKey().startsWith(lang) && StringUtils.hasText(e.getValue()))
                .map(Map.Entry::getValue).findFirst()
                .orElse(names.values().stream().filter(StringUtils::hasText).findFirst().orElse(null));
    }

    @Transactional
    ReasonView create(ReasonSave in) {
        String code = in.code().strip().toUpperCase();
        Map<String, String> names = clean(in.names());
        boolean exists = jdbc.sql("select count(*) from equipment.downtime_reason where code = :c").param("c", code)
                .query(Integer.class).single() > 0;
        if (exists) {
            throw BusinessException.conflict("equipment.downtimeReason.codeExists", code);
        }
        String user = CurrentUser.username();
        long id = jdbc.sql("""
                        insert into equipment.downtime_reason (code, names, category, sort_order, created_by, created_at,
                            updated_by, updated_at)
                        values (:c, cast(:n as jsonb), :cat, :s, :u, now(), :u, now()) returning id""")
                .param("c", code).param("n", json.writeValueAsString(names)).param("cat", in.category().name())
                .param("s", in.sortOrder() == null ? 0 : in.sortOrder()).param("u", user)
                .query(Long.class).single();
        audit.record(ENTITY, id, AuditLog.CREATE, code, Map.of("names", names, "category", in.category().name()));
        return view(id);
    }

    @Transactional
    ReasonView update(long id, ReasonSave in) {
        Current c = current(id);
        String code = in.code().strip().toUpperCase();
        if (c.system() && (!c.code().equals(code) || c.category() != in.category())) {
            throw BusinessException.conflict("equipment.downtimeReason.systemLocked");
        }
        if (!c.code().equals(code)) {
            boolean exists = jdbc.sql("select count(*) from equipment.downtime_reason where code = :c and id <> :id")
                    .param("c", code).param("id", id).query(Integer.class).single() > 0;
            if (exists) {
                throw BusinessException.conflict("equipment.downtimeReason.codeExists", code);
            }
        }
        Map<String, String> names = clean(in.names());
        int n = jdbc.sql("""
                        update equipment.downtime_reason set code = :c, names = cast(:n as jsonb), category = :cat,
                            sort_order = :s, version = version + 1, updated_by = :u, updated_at = now()
                        where id = :id and version = :v""")
                .param("c", code).param("n", json.writeValueAsString(names)).param("cat", in.category().name())
                .param("s", in.sortOrder() == null ? 0 : in.sortOrder()).param("u", CurrentUser.username())
                .param("id", id).param("v", in.version() == null ? c.version() : in.version()).update();
        if (n == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, id, AuditLog.UPDATE, code, Map.of("names", names, "category", in.category().name()));
        return view(id);
    }

    @Transactional
    ReasonView setStatus(long id, ReasonStatus status) {
        Current c = current(id);
        if (c.system() && status == ReasonStatus.INACTIVE) {
            throw BusinessException.conflict("equipment.downtimeReason.systemLocked");
        }
        jdbc.sql("""
                        update equipment.downtime_reason set status = :st, version = version + 1, updated_by = :u,
                            updated_at = now()
                        where id = :id""")
                .param("st", status.name()).param("u", CurrentUser.username()).param("id", id).update();
        audit.record(ENTITY, id, AuditLog.UPDATE, c.code(), Map.of("status", status.name()));
        return view(id);
    }

    private record Current(String code, Category category, boolean system, int version) {
    }

    private Current current(long id) {
        return jdbc.sql("select code, category, system, version from equipment.downtime_reason where id = :id")
                .param("id", id)
                .query((rs, i) -> new Current(rs.getString(1), Category.valueOf(rs.getString(2)), rs.getBoolean(3),
                        rs.getInt(4)))
                .optional().orElseThrow(() -> BusinessException.notFound("equipment.downtime.reasonNotFound"));
    }

    private ReasonView view(long id) {
        return list(false).stream().filter(r -> r.id() == id).findFirst()
                .orElseThrow(() -> BusinessException.notFound("equipment.downtime.reasonNotFound"));
    }

    private static Map<String, String> clean(Map<String, String> names) {
        Map<String, String> result = new LinkedHashMap<>();
        names.forEach((k, v) -> {
            if (StringUtils.hasText(k) && StringUtils.hasText(v)) {
                String value = v.strip();
                result.put(k.strip(), value.length() > 100 ? value.substring(0, 100) : value);
            }
        });
        if (result.isEmpty()) {
            throw new BusinessException("equipment.downtimeReason.nameRequired");
        }
        return result;
    }
}
