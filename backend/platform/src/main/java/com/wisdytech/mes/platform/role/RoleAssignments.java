package com.wisdytech.mes.platform.role;

import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户和角色的对应关系（表 {@code platform.user_role}）。角色管理（给角色加用户）和用户管理（给用户选角色）都通过这里改，
 * 保证两边的规则一样：
 * <ul>
 *   <li><b>不能授予自己没有的权限</b>：只能把权限范围不超过自己的角色分给别人，防止有"编辑角色"权限的人给自己提权；</li>
 *   <li><b>至少保留一个能用的管理员</b>：管理员角色里必须至少有一个启用的用户，否则就没人能管理系统了。</li>
 * </ul>
 */
@Component
public class RoleAssignments {

    static final String ENTITY = "platform.user_role";

    private final JdbcClient jdbc;
    private final PermissionCatalog catalog;
    private final AuditLog audit;

    RoleAssignments(JdbcClient jdbc, PermissionCatalog catalog, AuditLog audit) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.audit = audit;
    }

    /** 一个用户的角色（未删除的）。 */
    public record RoleRef(long id, String code, String name) {
    }

    public Map<Long, List<RoleRef>> rolesOf(Collection<Long> userIds) {
        Map<Long, List<RoleRef>> result = new LinkedHashMap<>();
        if (userIds.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                        select ur.user_id, r.id, r.code, r.name from platform.user_role ur
                        join platform.role r on r.id = ur.role_id and not r.deleted
                        where ur.user_id in (:ids) order by r.code""")
                .param("ids", userIds)
                .query((rs, n) -> {
                    result.computeIfAbsent(rs.getLong("user_id"), k -> new ArrayList<>())
                            .add(new RoleRef(rs.getLong("id"), rs.getString("code"), rs.getString("name")));
                    return null;
                }).list();
        return result;
    }

    /** 把用户的角色改成 {@code roleIds}。只检查新加的角色；去掉角色不受"不能授予"的限制。 */
    public void replace(long userId, String username, Collection<Long> roleIds) {
        Set<Long> current = new HashSet<>(jdbc.sql("select role_id from platform.user_role where user_id = :u")
                .param("u", userId).query(Long.class).list());
        Set<Long> target = new HashSet<>(roleIds);
        Set<Long> added = new HashSet<>(target);
        added.removeAll(current);
        Set<Long> removed = new HashSet<>(current);
        removed.removeAll(target);
        checkRolesExist(added);
        checkCanGrant(added);
        for (Long roleId : added) {
            add(userId, roleId);
        }
        for (Long roleId : removed) {
            jdbc.sql("delete from platform.user_role where user_id = :u and role_id = :r")
                    .param("u", userId).param("r", roleId).update();
        }
        if (!added.isEmpty() || !removed.isEmpty()) {
            audit.record(ENTITY, userId, AuditLog.UPDATE, username, Map.of("added", added, "removed", removed));
            checkAdminRemains();
        }
    }

    /** 给角色加用户（已经有这个角色的跳过）。 */
    void addUsers(long roleId, String roleCode, Collection<Long> userIds) {
        checkCanGrant(List.of(roleId));
        int count = jdbc.sql("select count(*) from platform.user_account where id in (:ids) and not deleted")
                .param("ids", userIds).query(Integer.class).single();
        if (count != new HashSet<>(userIds).size()) {
            throw BusinessException.notFound("platform.user.notFound", userIds);
        }
        for (Long userId : new HashSet<>(userIds)) {
            add(userId, roleId);
        }
        audit.record(ENTITY, roleId, AuditLog.UPDATE, roleCode, Map.of("addedUsers", userIds));
    }

    void removeUser(long roleId, String roleCode, long userId) {
        jdbc.sql("delete from platform.user_role where user_id = :u and role_id = :r")
                .param("u", userId).param("r", roleId).update();
        audit.record(ENTITY, roleId, AuditLog.UPDATE, roleCode, Map.of("removedUsers", List.of(userId)));
        checkAdminRemains();
    }

    /**
     * 不能授予自己没有的权限：这些角色的权限加起来，必须都在当前用户自己的权限里。
     * 管理员角色（全部权限）只有拥有全部权限的人才能分配。
     */
    public void checkCanGrant(Collection<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        Set<String> wanted = new HashSet<>(jdbc.sql("""
                        select permission from platform.role_permission where role_id in (:ids)""")
                .param("ids", roleIds).query(String.class).list());
        if (wanted.remove(PermissionCatalog.ALL)) {
            wanted.addAll(catalog.all());
        }
        wanted.retainAll(catalog.all());
        if (!PermissionCatalog.currentUserPermissions().containsAll(wanted)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.role.cannotGrant");
        }
    }

    /**
     * 管理员角色里至少要有一个启用的用户。在同一个事务里先改、后检查：不满足时抛出错误，前面的修改一起回滚。
     */
    public void checkAdminRemains() {
        int admins = jdbc.sql("""
                        select count(*) from platform.user_role ur
                        join platform.role r on r.id = ur.role_id and r.built_in and not r.deleted and r.enabled
                        join platform.user_account u on u.id = ur.user_id and not u.deleted and u.enabled""")
                .query(Integer.class).single();
        if (admins == 0) {
            throw BusinessException.conflict("platform.role.lastAdmin");
        }
    }

    private void checkRolesExist(Collection<Long> roleIds) {
        if (roleIds.isEmpty()) {
            return;
        }
        int found = jdbc.sql("select count(*) from platform.role where id in (:ids) and not deleted")
                .param("ids", roleIds).query(Integer.class).single();
        if (found != roleIds.size()) {
            throw BusinessException.notFound("platform.role.notFound", roleIds);
        }
    }

    private void add(long userId, long roleId) {
        jdbc.sql("insert into platform.user_role (user_id, role_id) values (:u, :r) on conflict do nothing")
                .param("u", userId).param("r", roleId).update();
    }
}
