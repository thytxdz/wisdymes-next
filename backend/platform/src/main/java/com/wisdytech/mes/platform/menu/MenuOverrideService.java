package com.wisdytech.mes.platform.menu;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.config.I18nProperties;
import com.wisdytech.mes.platform.menu.MenuDtos.MenuOverrideRow;
import com.wisdytech.mes.platform.menu.MenuDtos.MenuOverrideView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 菜单定制（2026-11-16 决策）：客户可以按语言改菜单名称、隐藏菜单、调整顺序和分组。
 * <p>
 * 菜单本身由代码声明（前端 layouts/menu.ts），这里只保存改过的部分：
 * <ul>
 *   <li>升级后新加的菜单按代码里的默认名称和位置出现，客户改过的名称不会被覆盖；</li>
 *   <li>隐藏只影响菜单和页面入口，<b>不影响权限</b>：别的页面还能照常用这个功能的数据（例如工单页面选物料）；</li>
 *   <li>一行改回和默认完全一样时，直接删掉这一行。</li>
 * </ul>
 * 这是"行内编辑"的样板：一次保存多行，逐行检查版本号，任何一行冲突整批都不保存。
 */
@Service
class MenuOverrideService {

    static final String ENTITY = "platform.menu";
    /** 菜单定制页面本身不能隐藏，否则改错了就再也找不回来 */
    static final String SELF_KEY = "platform.menu";

    private final MenuOverrideMapper mapper;
    private final AuditLog audit;
    private final I18nProperties i18n;

    MenuOverrideService(MenuOverrideMapper mapper, AuditLog audit, I18nProperties i18n) {
        this.mapper = mapper;
        this.audit = audit;
        this.i18n = i18n;
    }

    @Transactional(readOnly = true)
    List<MenuOverrideView> list() {
        return mapper.selectList(Wrappers.<MenuOverride>lambdaQuery().orderByAsc(MenuOverride::getMenuKey))
                .stream().map(MenuOverrideService::view).toList();
    }

    /**
     * 保存行内编辑的结果。每一行要么新建、要么修改、要么（改回默认时）删除；版本号对不上就整批回滚。
     */
    @Transactional
    List<MenuOverrideView> save(List<MenuOverrideRow> rows) {
        Map<String, MenuOverride> existing = existingByKey();
        Set<String> seen = new HashSet<>();
        for (MenuOverrideRow row : rows) {
            if (!seen.add(row.menuKey())) {
                throw new BusinessException("platform.menu.duplicateRow", row.menuKey());
            }
            Map<String, String> titles = cleanTitles(row.titles());
            boolean hidden = row.hidden();
            if (hidden && SELF_KEY.equals(row.menuKey())) {
                throw new BusinessException("platform.menu.cannotHideSelf");
            }
            MenuOverride current = existing.get(row.menuKey());
            if (!Objects.equals(current == null ? null : current.getVersion(), row.version())) {
                throw BusinessException.staleVersion();
            }
            boolean isDefault = titles.isEmpty() && !hidden && row.sortOrder() == null
                    && !StringUtils.hasText(row.parentKey());
            if (current == null && isDefault) {
                continue;
            }
            if (current != null && isDefault) {
                mapper.deleteById(current);
                audit.record(ENTITY, row.menuKey(), AuditLog.DELETE, row.menuKey(), Map.of("before", view(current)));
                continue;
            }
            MenuOverride target = current == null ? new MenuOverride() : current;
            MenuOverrideView before = current == null ? null : view(current);
            target.setMenuKey(row.menuKey());
            target.setTitles(new LinkedHashMap<>(titles));
            target.setHidden(hidden);
            target.setSortOrder(row.sortOrder());
            target.setParentKey(StringUtils.hasText(row.parentKey()) ? row.parentKey() : null);
            if (current == null) {
                try {
                    mapper.insert(target);
                } catch (DuplicateKeyException e) {
                    throw BusinessException.staleVersion();
                }
                audit.record(ENTITY, row.menuKey(), AuditLog.CREATE, row.menuKey(), Map.of("after", view(target)));
            } else {
                if (mapper.updateById(target) == 0) {
                    throw BusinessException.staleVersion();
                }
                audit.record(ENTITY, row.menuKey(), AuditLog.UPDATE, row.menuKey(),
                        Map.of("before", before, "after", view(target)));
            }
        }
        return list();
    }

    /** 恢复默认：删掉这些菜单的定制（为空表示全部）。 */
    @Transactional
    List<MenuOverrideView> reset(List<String> keys) {
        for (MenuOverride current : existingByKey().values()) {
            if (keys.isEmpty() || keys.contains(current.getMenuKey())) {
                mapper.deleteById(current);
                audit.record(ENTITY, current.getMenuKey(), AuditLog.DELETE, current.getMenuKey(),
                        Map.of("before", view(current), "reset", true));
            }
        }
        return list();
    }

    /**
     * 导入：用文件里的定制整体替换现在的（例如在测试环境配好，导入到正式环境）。
     */
    @Transactional
    List<MenuOverrideView> replaceAll(List<MenuOverrideRow> rows) {
        reset(List.of());
        // 刚删光了，所以每一行都按"新建"处理（不检查文件里带的版本号）
        return save(rows.stream().map(r -> new MenuOverrideRow(r.menuKey(), r.titles(), r.hidden(), r.sortOrder(),
                r.parentKey(), null)).toList());
    }

    /** 只保留支持的语言和非空的名称。 */
    private Map<String, String> cleanTitles(Map<String, String> titles) {
        Map<String, String> clean = new LinkedHashMap<>();
        titles.forEach((locale, title) -> {
            if (!i18n.isSupported(Locale.forLanguageTag(locale))) {
                throw new BusinessException("platform.i18n.unsupported", locale);
            }
            if (StringUtils.hasText(title)) {
                clean.put(Locale.forLanguageTag(locale).toLanguageTag(), title.strip());
            }
        });
        return clean;
    }

    private Map<String, MenuOverride> existingByKey() {
        Map<String, MenuOverride> map = new HashMap<>();
        mapper.selectList(Wrappers.lambdaQuery()).forEach(m -> map.put(m.getMenuKey(), m));
        return map;
    }

    private static MenuOverrideView view(MenuOverride m) {
        Map<String, String> titles = new LinkedHashMap<>();
        if (m.getTitles() != null) {
            m.getTitles().forEach((k, v) -> titles.put(k, String.valueOf(v)));
        }
        return new MenuOverrideView(m.getMenuKey(), titles, Boolean.TRUE.equals(m.getHidden()), m.getSortOrder(),
                m.getParentKey(), m.getVersion() == null ? 0 : m.getVersion(), m.getUpdatedBy(), m.getUpdatedAt());
    }
}
