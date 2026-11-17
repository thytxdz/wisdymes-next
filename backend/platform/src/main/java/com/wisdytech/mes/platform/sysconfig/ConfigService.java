package com.wisdytech.mes.platform.sysconfig;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.ConfigGroup;
import com.wisdytech.mes.platform.ConfigItem;
import com.wisdytech.mes.platform.SystemConfig;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ChangedItem;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ConfigGroupView;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ConfigItemView;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.ConfigSectionView;
import com.wisdytech.mes.platform.sysconfig.ConfigDtos.OptionView;
import org.springframework.context.MessageSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 系统配置：按代码声明的 {@link ConfigGroup} 显示和修改，数据库里只存改过的值。
 * <p>
 * 每组配置有自己的权限（{@link ConfigGroup#permission()}），所以权限在这里检查，而不是在 Controller 上。
 */
@Service
class ConfigService implements SystemConfig {

    static final String ENTITY = "platform.config";

    private final Map<String, ConfigGroup> groups = new LinkedHashMap<>();
    private final Map<String, ConfigItem> items = new HashMap<>();
    private final ConfigValueMapper mapper;
    private final AuditLog audit;
    private final MessageSource messages;

    ConfigService(List<ConfigGroup> declared, ConfigValueMapper mapper, AuditLog audit, MessageSource messages) {
        declared.stream()
                .sorted((a, b) -> {
                    // 平台（系统管理）的配置排在最后，其他按编码排序
                    int platform = Boolean.compare(a.module().equals("platform"), b.module().equals("platform"));
                    return platform != 0 ? platform : a.code().compareTo(b.code());
                })
                .forEach(g -> {
                    groups.put(g.code(), g);
                    g.items().forEach(i -> {
                        if (items.put(i.key(), i) != null) {
                            throw new IllegalStateException("配置项重复声明：" + i.key());
                        }
                    });
                });
        this.mapper = mapper;
        this.audit = audit;
        this.messages = messages;
    }

    // ---------- 给其他模块读取 ----------

    @Override
    public boolean bool(String key) {
        return (Boolean) current(key, ConfigItem.Type.BOOLEAN);
    }

    @Override
    public int integer(String key) {
        return ((Number) current(key, ConfigItem.Type.INTEGER)).intValue();
    }

    @Override
    public String text(String key) {
        ConfigItem item = item(key);
        if (item.type() != ConfigItem.Type.TEXT && item.type() != ConfigItem.Type.OPTION) {
            throw new IllegalArgumentException("配置项不是文本：" + key);
        }
        return (String) valueOf(item, mapper.selectOne(byKey(key)));
    }

    private Object current(String key, ConfigItem.Type type) {
        ConfigItem item = item(key);
        if (item.type() != type) {
            throw new IllegalArgumentException("配置项 " + key + " 的类型是 " + item.type());
        }
        return valueOf(item, mapper.selectOne(byKey(key)));
    }

    // ---------- 页面 ----------

    /** 当前用户能看到的配置组。{@code standalone} 为 false 时是通用"系统配置"页面上的组。 */
    @Transactional(readOnly = true)
    List<ConfigGroupView> list(boolean standalone, Locale locale) {
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        Map<String, ConfigValue> saved = savedValues();
        return groups.values().stream()
                .filter(g -> g.standalone() == standalone && granted.contains(g.permission() + ".read"))
                .map(g -> view(g, saved, granted, locale))
                .toList();
    }

    @Transactional(readOnly = true)
    ConfigGroupView get(String groupCode, Locale locale) {
        ConfigGroup group = group(groupCode);
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        requirePermission(group, "read", granted);
        return view(group, savedValues(), granted, locale);
    }

    @Transactional
    ConfigGroupView update(String groupCode, List<ChangedItem> changes, Locale locale) {
        ConfigGroup group = group(groupCode);
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        requirePermission(group, "edit", granted);
        Map<String, ConfigValue> saved = savedValues();

        Map<String, Object> after = new LinkedHashMap<>();
        group.items().forEach(i -> after.put(i.key(), valueOf(i, saved.get(i.key()))));
        for (ChangedItem change : changes) {
            ConfigItem item = itemOf(group, change.key());
            after.put(item.key(), checkValue(item, change.value()));
        }
        group.validator().validate(after);

        for (ChangedItem change : changes) {
            ConfigItem item = itemOf(group, change.key());
            Object value = after.get(item.key());
            ConfigValue existing = saved.get(item.key());
            Object before = valueOf(item, existing);
            if (!Objects.equals(existing == null ? null : existing.getVersion(), change.version())) {
                throw BusinessException.staleVersion();
            }
            if (Objects.equals(before, value)) {
                continue;
            }
            if (existing == null) {
                ConfigValue created = new ConfigValue();
                created.setConfigKey(item.key());
                created.setValue(Map.of(ConfigValue.VALUE, value));
                try {
                    mapper.insert(created);
                } catch (DuplicateKeyException e) {
                    // 两个人同时第一次修改同一个配置项
                    throw BusinessException.staleVersion();
                }
            } else {
                existing.setValue(Map.of(ConfigValue.VALUE, value));
                if (mapper.updateById(existing) == 0) {
                    throw BusinessException.staleVersion();
                }
            }
            audit.record(ENTITY, item.key(), AuditLog.UPDATE, item.key(),
                    Map.of("before", before, "after", value));
        }
        return view(group, savedValues(), granted, locale);
    }

    /** 恢复默认：删掉改过的值。 */
    @Transactional
    ConfigGroupView reset(String groupCode, List<String> keys, Locale locale) {
        ConfigGroup group = group(groupCode);
        Set<String> granted = PermissionCatalog.currentUserPermissions();
        requirePermission(group, "edit", granted);
        Map<String, ConfigValue> saved = savedValues();

        Map<String, Object> after = new LinkedHashMap<>();
        group.items().forEach(i -> after.put(i.key(),
                keys.contains(i.key()) ? i.defaultValue() : valueOf(i, saved.get(i.key()))));
        group.validator().validate(after);

        for (String key : keys) {
            ConfigItem item = itemOf(group, key);
            ConfigValue existing = saved.get(key);
            if (existing == null) {
                continue;
            }
            mapper.deleteById(existing);
            audit.record(ENTITY, key, AuditLog.UPDATE, key,
                    Map.of("before", valueOf(item, existing), "after", item.defaultValue(), "reset", true));
        }
        return view(group, savedValues(), granted, locale);
    }


    // ---------- 内部 ----------

    private ConfigGroupView view(ConfigGroup group, Map<String, ConfigValue> saved, Set<String> granted,
                                 Locale locale) {
        Map<String, List<ConfigItemView>> sections = new LinkedHashMap<>();
        for (ConfigItem item : group.items()) {
            ConfigValue value = saved.get(item.key());
            List<OptionView> options = item.options().stream()
                    .map(o -> new OptionView(o, label("config.option." + item.key() + "." + o, locale))).toList();
            sections.computeIfAbsent(item.section(), s -> new ArrayList<>()).add(new ConfigItemView(
                    item.key(), label("config.item." + item.key(), locale), label("config.hint." + item.key(), locale),
                    item.type(), valueOf(item, value), item.defaultValue(), item.min(), item.max(), options,
                    value != null, value == null ? null : value.getVersion(),
                    value == null ? null : value.getUpdatedBy(), value == null ? null : value.getUpdatedAt()));
        }
        List<ConfigSectionView> sectionViews = new ArrayList<>();
        sections.forEach((code, list) -> sectionViews.add(new ConfigSectionView(code,
                label("config.section." + group.code() + "." + code, locale), list)));
        return new ConfigGroupView(group.code(), label("config.group." + group.code(), locale), group.standalone(),
                granted.contains(group.permission() + ".edit"), sectionViews);
    }

    /** 检查并规范化用户填的值（例如 JSON 里的数字可能是 Long）。 */
    private static Object checkValue(ConfigItem item, Object value) {
        switch (item.type()) {
            case BOOLEAN -> {
                if (value instanceof Boolean b) {
                    return b;
                }
            }
            case INTEGER -> {
                if (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
                    long v = n.longValue();
                    if (v < item.min() || v > item.max()) {
                        throw new BusinessException("platform.config.outOfRange", item.min(), item.max());
                    }
                    return (int) v;
                }
            }
            case TEXT -> {
                if (value instanceof String s) {
                    String text = s.strip();
                    if (text.length() > item.max()) {
                        throw new BusinessException("platform.config.tooLong", item.max());
                    }
                    return text;
                }
            }
            case OPTION -> {
                if (value instanceof String s && item.options().contains(s)) {
                    return s;
                }
            }
        }
        throw new BusinessException("platform.config.badValue", String.valueOf(value));
    }

    private static Object valueOf(ConfigItem item, ConfigValue saved) {
        if (saved == null || saved.getValue() == null || !saved.getValue().containsKey(ConfigValue.VALUE)) {
            return item.defaultValue();
        }
        Object value = saved.getValue().get(ConfigValue.VALUE);
        // 数据库里存的数字读出来可能是 Long 或 Double，统一成 int
        return item.type() == ConfigItem.Type.INTEGER && value instanceof Number n ? n.intValue() : value;
    }

    private Map<String, ConfigValue> savedValues() {
        Map<String, ConfigValue> saved = new HashMap<>();
        mapper.selectList(Wrappers.lambdaQuery()).forEach(v -> saved.put(v.getConfigKey(), v));
        return saved;
    }

    private ConfigGroup group(String code) {
        ConfigGroup group = groups.get(code);
        if (group == null) {
            throw BusinessException.notFound("platform.config.groupNotFound", code);
        }
        return group;
    }

    private ConfigItem item(String key) {
        ConfigItem item = items.get(key);
        if (item == null) {
            throw new IllegalArgumentException("没有声明这个配置项：" + key);
        }
        return item;
    }

    private static ConfigItem itemOf(ConfigGroup group, String key) {
        return group.items().stream().filter(i -> i.key().equals(key)).findFirst()
                .orElseThrow(() -> new BusinessException("platform.config.itemNotFound", key));
    }

    private static void requirePermission(ConfigGroup group, String action, Set<String> granted) {
        if (!granted.contains(group.permission() + "." + action)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.auth.forbidden");
        }
    }

    private static LambdaQueryWrapper<ConfigValue> byKey(String key) {
        return Wrappers.<ConfigValue>lambdaQuery().eq(ConfigValue::getConfigKey, key);
    }

    private String label(String key, Locale locale) {
        return messages.getMessage(key, null, key, locale);
    }
}
