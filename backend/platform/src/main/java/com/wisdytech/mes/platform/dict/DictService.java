package com.wisdytech.mes.platform.dict;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.Dictionaries;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.config.I18nProperties;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import com.wisdytech.mes.platform.dict.DictDtos.BusinessValueView;
import com.wisdytech.mes.platform.dict.DictDtos.CreateBusinessValue;
import com.wisdytech.mes.platform.dict.DictDtos.DictView;
import com.wisdytech.mes.platform.dict.DictDtos.SystemLabelRow;
import com.wisdytech.mes.platform.dict.DictDtos.SystemValueView;
import com.wisdytech.mes.platform.dict.DictDtos.UpdateBusinessValue;
import com.wisdytech.mes.platform.dict.DictMappers.DictLabelOverrideMapper;
import com.wisdytech.mes.platform.dict.DictMappers.DictValueMapper;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * 字典配置：系统字典改显示名称，业务字典维护值。也实现 {@link Dictionaries} 给其他模块读取。
 * <p>
 * 显示名称的取法：客户改过的当前语言名称 → 代码里当前语言的默认名称（系统字典）→ 其他语言的名称 → 编码本身。
 */
@Service
class DictService implements Dictionaries {

    static final String ENTITY_LABEL = "platform.dict_label";
    static final String ENTITY_VALUE = "platform.dict_value";

    private final Map<String, Dictionary> dictionaries = new LinkedHashMap<>();
    private final DictValueMapper values;
    private final DictLabelOverrideMapper overrides;
    private final AuditLog audit;
    private final MessageSource messages;
    private final I18nProperties i18n;

    DictService(List<Dictionary> declared, DictValueMapper values, DictLabelOverrideMapper overrides, AuditLog audit,
                MessageSource messages, I18nProperties i18n) {
        declared.stream()
                .sorted(Comparator.comparing((Dictionary d) -> d.module().equals("platform")).thenComparing(Dictionary::code))
                .forEach(d -> {
                    if (dictionaries.put(d.code(), d) != null) {
                        throw new IllegalStateException("字典重复声明：" + d.code());
                    }
                });
        this.values = values;
        this.overrides = overrides;
        this.audit = audit;
        this.messages = messages;
        this.i18n = i18n;
    }

    // ---------- 给其他模块读取 ----------

    @Override
    public String label(String dictCode, String value) {
        Dictionary dict = dict(dictCode);
        Locale locale = LocaleContextHolder.getLocale();
        if (dict.kind() == Dictionary.Kind.SYSTEM) {
            DictLabelOverride o = overrides.selectOne(Wrappers.<DictLabelOverride>lambdaQuery()
                    .eq(DictLabelOverride::getDictCode, dictCode).eq(DictLabelOverride::getValue, value));
            return systemLabel(dict, value, o == null ? Map.of() : strings(o.getNames()), locale);
        }
        DictValue v = values.selectOne(Wrappers.<DictValue>lambdaQuery()
                .eq(DictValue::getDictCode, dictCode).eq(DictValue::getCode, value));
        return v == null ? value : pick(strings(v.getNames()), locale, value);
    }

    @Override
    public boolean isReferenceable(String dictCode, String value) {
        Dictionary dict = dict(dictCode);
        if (dict.kind() == Dictionary.Kind.SYSTEM) {
            return dict.values().contains(value);
        }
        return values.exists(Wrappers.<DictValue>lambdaQuery().eq(DictValue::getDictCode, dictCode)
                .eq(DictValue::getCode, value).eq(DictValue::getStatus, DataStatus.ACTIVE));
    }

    @Override
    public List<Option> options(String dictCode) {
        Dictionary dict = dict(dictCode);
        Map<String, String> labels = labels(dict, LocaleContextHolder.getLocale());
        if (dict.kind() == Dictionary.Kind.SYSTEM) {
            return dict.values().stream().map(v -> new Option(v, labels.get(v))).toList();
        }
        return businessValues(dictCode).stream().filter(v -> v.getStatus() == DataStatus.ACTIVE)
                .map(v -> new Option(v.getCode(), labels.get(v.getCode()))).toList();
    }

    // ---------- 页面 ----------

    /** 当前用户能看到的字典。 */
    @Transactional(readOnly = true)
    List<DictView> list(Dictionary.Kind kind) {
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        Locale locale = LocaleContextHolder.getLocale();
        Map<String, Long> counts = new HashMap<>();
        values.selectList(Wrappers.<DictValue>lambdaQuery().select(DictValue::getDictCode))
                .forEach(v -> counts.merge(v.getDictCode(), 1L, Long::sum));
        return dictionaries.values().stream()
                .filter(d -> d.kind() == kind && granted.contains(d.readPermission()))
                .map(d -> new DictView(d.code(), text("dict.name." + d.code(), locale),
                        text("dict.hint." + d.code(), locale), d.kind(), d.module(),
                        text("permission.module." + d.module(), locale),
                        d.kind() == Dictionary.Kind.SYSTEM ? d.values().size() : counts.getOrDefault(d.code(), 0L).intValue(),
                        granted.contains(d.editPermission())))
                .toList();
    }

    /** 所有字典在当前语言下的显示名称：{字典: {值: 名称}}。前端登录后取一次，列表和下拉都用它。 */
    @Transactional(readOnly = true)
    Map<String, Map<String, String>> allLabels() {
        Locale locale = LocaleContextHolder.getLocale();
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        dictionaries.values().forEach(d -> result.put(d.code(), labels(d, locale)));
        return result;
    }

    @Transactional(readOnly = true)
    List<SystemValueView> systemValues(String dictCode) {
        Dictionary dict = readable(dictCode, Dictionary.Kind.SYSTEM);
        Map<String, DictLabelOverride> saved = savedOverrides(dictCode);
        return dict.values().stream().map(v -> {
            DictLabelOverride o = saved.get(v);
            Map<String, String> defaults = new LinkedHashMap<>();
            i18n.supported().forEach(l -> defaults.put(l.toLanguageTag(), text(defaultKey(dict, v), l)));
            return new SystemValueView(v, defaults, o == null ? Map.of() : strings(o.getNames()),
                    o == null ? null : o.getVersion());
        }).toList();
    }

    /**
     * 保存系统字典改过的显示名称（行内编辑，一次多行）。名称都留空的行表示恢复默认。版本号对不上整批回滚。
     */
    @Transactional
    List<SystemValueView> saveSystemLabels(String dictCode, List<SystemLabelRow> rows) {
        Dictionary dict = editable(dictCode, Dictionary.Kind.SYSTEM);
        Map<String, DictLabelOverride> saved = savedOverrides(dictCode);
        for (SystemLabelRow row : rows) {
            if (!dict.values().contains(row.value())) {
                throw new BusinessException("platform.dict.valueNotFound", row.value());
            }
            DictLabelOverride current = saved.get(row.value());
            if (!Objects.equals(current == null ? null : current.getVersion(), row.version())) {
                throw BusinessException.staleVersion();
            }
            Map<String, String> names = cleanNames(row.names());
            Map<String, String> before = current == null ? Map.of() : strings(current.getNames());
            if (names.equals(before)) {
                continue;
            }
            if (names.isEmpty()) {
                overrides.deleteById(current);
            } else if (current == null) {
                DictLabelOverride created = new DictLabelOverride();
                created.setDictCode(dictCode);
                created.setValue(row.value());
                created.setNames(new LinkedHashMap<>(names));
                try {
                    overrides.insert(created);
                } catch (DuplicateKeyException e) {
                    throw BusinessException.staleVersion();
                }
            } else {
                current.setNames(new LinkedHashMap<>(names));
                if (overrides.updateById(current) == 0) {
                    throw BusinessException.staleVersion();
                }
            }
            audit.record(ENTITY_LABEL, dictCode + ":" + row.value(), AuditLog.UPDATE, dictCode,
                    Map.of("value", row.value(), "before", before, "after", names));
        }
        return systemValues(dictCode);
    }

    @Transactional(readOnly = true)
    List<BusinessValueView> listBusinessValues(String dictCode) {
        readable(dictCode, Dictionary.Kind.BUSINESS);
        return businessValues(dictCode).stream().map(DictService::view).toList();
    }

    @Transactional
    BusinessValueView create(String dictCode, CreateBusinessValue request) {
        editable(dictCode, Dictionary.Kind.BUSINESS);
        if (codeExists(dictCode, request.code())) {
            throw BusinessException.conflict("platform.dict.codeDuplicated", request.code());
        }
        DictValue value = new DictValue();
        value.setDictCode(dictCode);
        value.setCode(request.code());
        value.setNames(new LinkedHashMap<>(cleanNames(request.names())));
        value.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        value.setRemark(StringUtils.hasText(request.remark()) ? request.remark().strip() : null);
        value.setStatus(DataStatus.initial(request.activate()));
        completeness(value).requireIfNotDraft(value.getStatus());
        try {
            values.insert(value);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.dict.codeDuplicated", request.code());
        }
        BusinessValueView created = view(values.selectById(value.getId()));
        audit.record(ENTITY_VALUE, created.id(), AuditLog.CREATE, dictCode + ":" + created.code(),
                Map.of("after", created));
        return created;
    }

    @Transactional
    BusinessValueView update(String dictCode, long id, UpdateBusinessValue request) {
        editable(dictCode, Dictionary.Kind.BUSINESS);
        DictValue value = load(dictCode, id);
        if (!value.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        BusinessValueView before = view(value);
        if (!value.getCode().equals(request.code())) {
            value.getStatus().checkCodeChangeable();
            if (codeExists(dictCode, request.code())) {
                throw BusinessException.conflict("platform.dict.codeDuplicated", request.code());
            }
            value.setCode(request.code());
        }
        value.setNames(new LinkedHashMap<>(cleanNames(request.names())));
        value.setSortOrder(request.sortOrder());
        value.setRemark(StringUtils.hasText(request.remark()) ? request.remark().strip() : null);
        completeness(value).requireIfNotDraft(value.getStatus());
        try {
            if (values.updateById(value) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.dict.codeDuplicated", request.code());
        }
        BusinessValueView after = view(values.selectById(id));
        audit.record(ENTITY_VALUE, id, AuditLog.UPDATE, dictCode + ":" + after.code(),
                Map.of("before", before, "after", after));
        return after;
    }

    /** 只有草稿能删除：启用过的值可能已经被历史数据引用，只能停用。 */
    @Transactional
    void delete(String dictCode, long id) {
        editable(dictCode, Dictionary.Kind.BUSINESS);
        DictValue value = load(dictCode, id);
        value.getStatus().checkDeletable();
        values.deleteById(value);
        audit.record(ENTITY_VALUE, id, AuditLog.DELETE, dictCode + ":" + value.getCode(),
                Map.of("before", view(value)));
    }

    /** 批量启用：有一个值还没填名称，整批都不启用。 */
    @Transactional
    void activate(String dictCode, List<Long> ids) {
        editable(dictCode, Dictionary.Kind.BUSINESS);
        Completeness.Batch batch = Completeness.batch();
        for (Long id : ids.stream().distinct().toList()) {
            DictValue value = load(dictCode, id);
            batch.add(value.getCode(), completeness(value));
        }
        batch.orThrow();
        changeStatus(dictCode, ids, DataStatus::activate);
    }

    /** 启用前必填（2026-11-17 决策）：至少一种语言的名称。草稿可以先不填。 */
    private static Completeness completeness(DictValue v) {
        return Completeness.check().require("names", "platform.dict.field.names", v.getNames());
    }

    @Transactional
    void deactivate(String dictCode, List<Long> ids) {
        changeStatus(dictCode, ids, DataStatus::deactivate);
    }

    private void changeStatus(String dictCode, List<Long> ids, UnaryOperator<DataStatus> change) {
        editable(dictCode, Dictionary.Kind.BUSINESS);
        for (Long id : ids.stream().distinct().toList()) {
            DictValue value = load(dictCode, id);
            DataStatus before = value.getStatus();
            DataStatus after = change.apply(before);
            if (before == after) {
                continue;
            }
            value.setStatus(after);
            if (values.updateById(value) == 0) {
                throw BusinessException.staleVersion();
            }
            audit.record(ENTITY_VALUE, id, AuditLog.UPDATE, dictCode + ":" + value.getCode(),
                    Map.of("before", Map.of("status", before), "after", Map.of("status", after)));
        }
    }

    // ---------- 内部 ----------

    private Map<String, String> labels(Dictionary dict, Locale locale) {
        Map<String, String> labels = new LinkedHashMap<>();
        if (dict.kind() == Dictionary.Kind.SYSTEM) {
            Map<String, DictLabelOverride> saved = savedOverrides(dict.code());
            dict.values().forEach(v -> labels.put(v, systemLabel(dict, v,
                    saved.containsKey(v) ? strings(saved.get(v).getNames()) : Map.of(), locale)));
        } else {
            businessValues(dict.code()).forEach(v -> labels.put(v.getCode(), pick(strings(v.getNames()), locale, v.getCode())));
        }
        return labels;
    }

    private String systemLabel(Dictionary dict, String value, Map<String, String> custom, Locale locale) {
        String mine = custom.get(locale.toLanguageTag());
        return StringUtils.hasText(mine) ? mine : text(defaultKey(dict, value), locale);
    }

    /** 当前语言的名称；没有就用任何一种语言的名称；都没有就用编码。 */
    private static String pick(Map<String, String> names, Locale locale, String fallback) {
        String mine = names.get(locale.toLanguageTag());
        if (StringUtils.hasText(mine)) {
            return mine;
        }
        return names.values().stream().filter(StringUtils::hasText).findFirst().orElse(fallback);
    }

    private List<DictValue> businessValues(String dictCode) {
        return values.selectList(Wrappers.<DictValue>lambdaQuery().eq(DictValue::getDictCode, dictCode)
                .orderByAsc(DictValue::getSortOrder).orderByAsc(DictValue::getCode));
    }

    private Map<String, DictLabelOverride> savedOverrides(String dictCode) {
        Map<String, DictLabelOverride> saved = new HashMap<>();
        overrides.selectList(Wrappers.<DictLabelOverride>lambdaQuery().eq(DictLabelOverride::getDictCode, dictCode))
                .forEach(o -> saved.put(o.getValue(), o));
        return saved;
    }

    private boolean codeExists(String dictCode, String code) {
        return values.exists(Wrappers.<DictValue>lambdaQuery().eq(DictValue::getDictCode, dictCode)
                .eq(DictValue::getCode, code));
    }

    private DictValue load(String dictCode, long id) {
        DictValue value = values.selectById(id);
        if (value == null || !value.getDictCode().equals(dictCode)) {
            throw BusinessException.notFound("platform.dict.valueNotFound", id);
        }
        return value;
    }

    /** 只保留支持的语言和非空的名称。 */
    private Map<String, String> cleanNames(Map<String, String> names) {
        Map<String, String> clean = new LinkedHashMap<>();
        names.forEach((tag, name) -> {
            Locale locale = Locale.forLanguageTag(tag);
            if (!i18n.isSupported(locale)) {
                throw new BusinessException("platform.i18n.unsupported", tag);
            }
            if (StringUtils.hasText(name)) {
                clean.put(locale.toLanguageTag(), name.strip());
            }
        });
        return clean;
    }

    private Dictionary dict(String code) {
        Dictionary dict = dictionaries.get(code);
        if (dict == null) {
            throw new IllegalArgumentException("没有声明这个字典：" + code);
        }
        return dict;
    }

    private Dictionary readable(String code, Dictionary.Kind kind) {
        Dictionary dict = dictionaries.get(code);
        if (dict == null || dict.kind() != kind) {
            throw BusinessException.notFound("platform.dict.notFound", code);
        }
        if (!PermissionCatalog.currentUserPermissions().contains(dict.readPermission())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.forbidden");
        }
        return dict;
    }

    private Dictionary editable(String code, Dictionary.Kind kind) {
        Dictionary dict = readable(code, kind);
        if (!PermissionCatalog.currentUserPermissions().contains(dict.editPermission())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.forbidden");
        }
        return dict;
    }

    private static String defaultKey(Dictionary dict, String value) {
        return "dict.value." + dict.code() + "." + value;
    }

    private String text(String key, Locale locale) {
        return messages.getMessage(key, null, key, locale);
    }

    private static Map<String, String> strings(Map<String, Object> map) {
        Map<String, String> result = new LinkedHashMap<>();
        if (map != null) {
            map.forEach((k, v) -> result.put(k, v == null ? null : String.valueOf(v)));
        }
        return result;
    }

    private static BusinessValueView view(DictValue v) {
        return new BusinessValueView(v.getId(), v.getCode(), strings(v.getNames()), v.getSortOrder(), v.getStatus(),
                completeness(v).missingFields(), v.getRemark(), v.getVersion(), v.getUpdatedBy(), v.getUpdatedAt());
    }
}
