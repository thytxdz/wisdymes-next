package com.wisdytech.mes.platform.role;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.role.RoleDtos.CopyRole;
import com.wisdytech.mes.platform.role.RoleDtos.CreateRole;
import com.wisdytech.mes.platform.role.RoleDtos.RolePermissionsView;
import com.wisdytech.mes.platform.role.RoleDtos.RoleUserView;
import com.wisdytech.mes.platform.role.RoleDtos.RoleView;
import com.wisdytech.mes.platform.role.RoleDtos.UpdateRole;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 角色的业务规则。
 * <ul>
 *   <li>内置的管理员角色拥有全部权限（{@code *}）：不能删除、停用，也不能改权限；</li>
 *   <li>不能授予自己没有的权限（见 {@link RoleAssignments}）；</li>
 *   <li>还有用户的角色不能删除，要先把用户移走；</li>
 *   <li>改权限立即生效（每个请求都按数据库刷新权限），每次修改都写审计日志，记录加了哪些、去掉了哪些。</li>
 * </ul>
 */
@Service
class RoleService {

    static final String ENTITY = "platform.role";

    private final RoleMapper mapper;
    private final JdbcClient jdbc;
    private final PermissionCatalog catalog;
    private final RoleAssignments assignments;
    private final AuditLog audit;

    RoleService(RoleMapper mapper, JdbcClient jdbc, PermissionCatalog catalog, RoleAssignments assignments,
                AuditLog audit) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.assignments = assignments;
        this.audit = audit;
    }

    /** 全部角色（角色一般只有几十个，一次返回）。内置角色排在最前。 */
    @Transactional(readOnly = true)
    List<RoleView> list() {
        Map<Long, Integer> counts = new HashMap<>();
        jdbc.sql("""
                        select ur.role_id, count(*) as n from platform.user_role ur
                        join platform.user_account u on u.id = ur.user_id and not u.deleted
                        group by ur.role_id""")
                .query((rs, n) -> counts.put(rs.getLong("role_id"), rs.getInt("n"))).list();
        return mapper.selectList(Wrappers.<Role>lambdaQuery().orderByDesc(Role::getBuiltIn).orderByAsc(Role::getCode))
                .stream().map(r -> view(r, counts.getOrDefault(r.getId(), 0))).toList();
    }

    @Transactional(readOnly = true)
    RoleView get(long id) {
        Role role = load(id);
        return view(role, userCount(id));
    }

    @Transactional
    RoleView create(CreateRole request) {
        if (existsByCode(request.code())) {
            throw BusinessException.conflict("platform.role.codeDuplicated", request.code());
        }
        Role role = new Role();
        role.setCode(request.code());
        role.setEnabled(true);
        role.setBuiltIn(false);
        apply(role, request.name(), request.remark(), request.ext());
        insert(role);
        RoleView created = get(role.getId());
        audit.record(ENTITY, created.id(), AuditLog.CREATE, created.code(), Map.of("after", created));
        return created;
    }

    @Transactional
    RoleView update(long id, UpdateRole request) {
        Role role = load(id);
        if (!role.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        if (Boolean.TRUE.equals(role.getBuiltIn()) && !request.enabled()) {
            throw BusinessException.conflict("platform.role.builtIn");
        }
        RoleView before = view(role, 0);
        role.setEnabled(request.enabled());
        apply(role, request.name(), request.remark(), request.ext());
        if (mapper.updateById(role) == 0) {
            throw BusinessException.staleVersion();
        }
        RoleView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, after.code(), Map.of("before", before, "after", after));
        return after;
    }

    /** 软删除。还有用户的角色不能删；内置角色不能删。 */
    @Transactional
    void delete(long id) {
        Role role = load(id);
        if (Boolean.TRUE.equals(role.getBuiltIn())) {
            throw BusinessException.conflict("platform.role.builtIn");
        }
        int users = userCount(id);
        if (users > 0) {
            throw BusinessException.conflict("platform.role.hasUsers", role.getCode(), users);
        }
        List<String> permissions = permissionsOf(id);
        jdbc.sql("delete from platform.role_permission where role_id = :id").param("id", id).update();
        jdbc.sql("delete from platform.user_role where role_id = :id").param("id", id).update();
        mapper.deleteById(role);
        audit.record(ENTITY, id, AuditLog.DELETE, role.getCode(),
                Map.of("before", view(role, 0), "permissions", permissions));
    }

    /** 复制角色：权限一样，不复制用户。复制管理员角色得到的是当前声明的全部权限（不是 *）。 */
    @Transactional
    RoleView copy(long id, CopyRole request) {
        Role source = load(id);
        Set<String> permissions = new TreeSet<>(permissionsOf(id));
        if (permissions.remove(PermissionCatalog.ALL)) {
            permissions.addAll(catalog.all());
        }
        permissions.retainAll(catalog.all());
        checkCanGrant(permissions);
        RoleView created = create(new CreateRole(request.code(), request.name(), source.getRemark(), source.getExt()));
        savePermissions(created.id(), permissions);
        audit.record(ENTITY, created.id(), AuditLog.UPDATE, created.code(),
                Map.of("copiedFrom", source.getCode(), "added", permissions));
        return get(created.id());
    }

    @Transactional(readOnly = true)
    RolePermissionsView permissions(long id) {
        Role role = load(id);
        List<String> permissions = permissionsOf(id);
        return new RolePermissionsView(permissions.contains(PermissionCatalog.ALL),
                permissions.stream().filter(catalog::isDeclared).sorted().toList(), role.getVersion());
    }

    /**
     * 保存角色的权限（整体替换）。只能加自己有的权限；去掉权限不受限制。
     * 角色的版本号加一，两个人同时改同一个角色的权限时，后保存的人会收到"已被修改"。
     */
    @Transactional
    RolePermissionsView updatePermissions(long id, List<String> requested, int version) {
        Role role = load(id);
        if (Boolean.TRUE.equals(role.getBuiltIn())) {
            throw BusinessException.conflict("platform.role.builtIn");
        }
        if (!role.getVersion().equals(version)) {
            throw BusinessException.staleVersion();
        }
        Set<String> target = new TreeSet<>(requested);
        for (String permission : target) {
            if (!catalog.isDeclared(permission)) {
                throw new BusinessException("platform.role.permissionUnknown", permission);
            }
        }
        Set<String> current = new TreeSet<>(permissionsOf(id));
        Set<String> added = new TreeSet<>(target);
        added.removeAll(current);
        Set<String> removed = new TreeSet<>(current);
        removed.removeAll(target);
        checkCanGrant(added);
        // 用更新角色本身来占用版本号（乐观锁）
        if (mapper.updateById(role) == 0) {
            throw BusinessException.staleVersion();
        }
        jdbc.sql("delete from platform.role_permission where role_id = :id").param("id", id).update();
        savePermissions(id, target);
        if (!added.isEmpty() || !removed.isEmpty()) {
            audit.record(ENTITY, id, "PERMISSION", role.getCode(), Map.of("added", added, "removed", removed));
        }
        return permissions(id);
    }

    @Transactional(readOnly = true)
    List<RoleUserView> users(long id) {
        load(id);
        // 组织名称和用户在同一个 schema（platform），可以直接关联
        return jdbc.sql("""
                        select u.id, u.username, u.display_name, o.name as org_name, u.enabled
                        from platform.user_role ur
                        join platform.user_account u on u.id = ur.user_id and not u.deleted
                        left join platform.org_unit o on o.id = u.org_unit_id
                        where ur.role_id = :id order by u.username""")
                .param("id", id)
                .query((rs, n) -> new RoleUserView(rs.getLong("id"), rs.getString("username"),
                        rs.getString("display_name"), rs.getString("org_name"), rs.getBoolean("enabled")))
                .list();
    }

    @Transactional
    void addUsers(long id, List<Long> userIds) {
        Role role = load(id);
        assignments.addUsers(id, role.getCode(), userIds);
    }

    @Transactional
    void removeUser(long id, long userId) {
        Role role = load(id);
        assignments.removeUser(id, role.getCode(), userId);
    }

    private void checkCanGrant(Set<String> permissions) {
        if (!PermissionCatalog.currentUserPermissions().containsAll(permissions)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "platform.role.cannotGrant");
        }
    }

    private void savePermissions(long roleId, Set<String> permissions) {
        for (String permission : permissions) {
            jdbc.sql("insert into platform.role_permission (role_id, permission) values (:id, :p)")
                    .param("id", roleId).param("p", permission).update();
        }
    }

    private List<String> permissionsOf(long roleId) {
        return jdbc.sql("select permission from platform.role_permission where role_id = :id")
                .param("id", roleId).query(String.class).list();
    }

    private int userCount(long roleId) {
        return jdbc.sql("""
                        select count(*) from platform.user_role ur
                        join platform.user_account u on u.id = ur.user_id and not u.deleted
                        where ur.role_id = :id""")
                .param("id", roleId).query(Integer.class).single();
    }

    private boolean existsByCode(String code) {
        return mapper.exists(Wrappers.<Role>lambdaQuery().eq(Role::getCode, code));
    }

    private void insert(Role role) {
        try {
            mapper.insert(role);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.role.codeDuplicated", role.getCode());
        }
    }

    private Role load(long id) {
        Role role = mapper.selectById(id);
        if (role == null) {
            throw BusinessException.notFound("platform.role.notFound", id);
        }
        return role;
    }

    private static RoleView view(Role r, int userCount) {
        return new RoleView(r.getId(), r.getCode(), r.getName(), Boolean.TRUE.equals(r.getEnabled()),
                Boolean.TRUE.equals(r.getBuiltIn()), r.getRemark(), r.getExt(), userCount, r.getVersion(),
                r.getUpdatedBy(), r.getUpdatedAt());
    }

    private static void apply(Role role, String name, String remark, Map<String, Object> ext) {
        role.setName(name.strip());
        role.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        role.setExt(ext == null ? Map.of() : ext);
    }
}
