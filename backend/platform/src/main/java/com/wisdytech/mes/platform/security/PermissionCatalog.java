package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.MessageSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 系统里所有模块声明的权限（{@link PermissionGroup}），以及它们在界面上的名称。
 * <p>
 * 只在平台模块内部使用（角色管理、登录），其他模块看不到这个类。
 */
@Component
public class PermissionCatalog {

    /** 拥有这个权限的角色，自动获得系统里所有模块声明的全部权限。只有内置的管理员角色有它。 */
    public static final String ALL = "*";

    /** 平台模块（系统管理）排在最后，其他模块按编码排序。 */
    private static final String PLATFORM = "platform";

    private final List<PermissionGroup> groups;
    private final Set<String> all;
    private final MessageSource messages;

    PermissionCatalog(List<PermissionGroup> groups, MessageSource messages) {
        this.groups = groups.stream()
                .sorted(Comparator.comparing((PermissionGroup g) -> PLATFORM.equals(g.module()))
                        .thenComparing(PermissionGroup::code))
                .toList();
        this.all = groups.stream().flatMap(g -> g.permissions().stream())
                .collect(Collectors.toCollection(TreeSet::new));
        this.messages = messages;
    }

    /** 全部权限编码，按字母排序。 */
    public Set<String> all() {
        return all;
    }

    public boolean isDeclared(String permission) {
        return all.contains(permission);
    }

    /** 当前请求的用户拥有的权限（已经把 {@code *} 展开成全部权限）。 */
    public static Set<String> currentUserPermissions() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return Set.of();
        }
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    /**
     * 按"模块 → 对象 → 动作"三层组织的权限树，名称按指定语言翻译。角色配置界面用它画勾选树。
     */
    public List<ModuleNode> tree(Locale locale) {
        Map<String, List<GroupNode>> byModule = new LinkedHashMap<>();
        for (PermissionGroup group : groups) {
            List<ActionNode> actions = group.actions().stream()
                    .map(a -> new ActionNode(group.permission(a), a, actionLabel(group, a, locale)))
                    .toList();
            byModule.computeIfAbsent(group.module(), m -> new ArrayList<>())
                    .add(new GroupNode(group.code(), label(groupKey(group), locale), actions));
        }
        List<ModuleNode> modules = new ArrayList<>();
        byModule.forEach((module, list) -> modules.add(new ModuleNode(module, label(moduleKey(module), locale), list)));
        return modules;
    }

    /** 每个声明的权限需要哪些翻译键。测试用它检查名称有没有漏写。 */
    public List<String> labelKeys() {
        List<String> keys = new ArrayList<>();
        groups.stream().map(PermissionGroup::module).distinct().forEach(m -> keys.add(moduleKey(m)));
        for (PermissionGroup group : groups) {
            keys.add(groupKey(group));
            group.actions().forEach(a -> keys.add(actionKey(group, a)));
        }
        return keys;
    }

    private String actionLabel(PermissionGroup group, String action, Locale locale) {
        return label(actionKey(group, action), locale);
    }

    private static String moduleKey(String module) {
        return "permission.module." + module;
    }

    private static String groupKey(PermissionGroup group) {
        return "permission.group." + group.code();
    }

    private static String actionKey(PermissionGroup group, String action) {
        return PermissionGroup.STANDARD_ACTIONS.contains(action)
                ? "permission.action." + action
                : "permission.action." + group.permission(action);
    }

    private String label(String key, Locale locale) {
        return messages.getMessage(key, null, key, locale);
    }

    /** 权限树的一个模块，例如"主数据"。 */
    public record ModuleNode(String code, String label, List<GroupNode> groups) {
    }

    /** 一个业务对象，例如"物料"。 */
    public record GroupNode(String code, String label, List<ActionNode> actions) {
    }

    /**
     * 一个动作，例如"新增"。
     *
     * @param permission 完整的权限编码，例如 {@code masterdata.material.create}
     */
    public record ActionNode(String permission, String action, String label) {
    }
}
