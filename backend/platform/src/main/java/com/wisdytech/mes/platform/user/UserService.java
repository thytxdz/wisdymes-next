package com.wisdytech.mes.platform.user;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.CurrentUser;
import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.role.RoleAssignments;
import com.wisdytech.mes.platform.role.RoleAssignments.RoleRef;
import com.wisdytech.mes.platform.security.LoginAttempts;
import com.wisdytech.mes.platform.security.PasswordService;
import com.wisdytech.mes.platform.user.UserDtos.CreateUser;
import com.wisdytech.mes.platform.user.UserDtos.UpdateUser;
import com.wisdytech.mes.platform.user.UserDtos.UserSearch;
import com.wisdytech.mes.platform.user.UserDtos.UserView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 用户管理的业务规则。
 * <ul>
 *   <li>用户名一律小写，创建后不能改；</li>
 *   <li>所属组织可以不填；填的话只能选启用的组织；</li>
 *   <li>只能分配权限范围不超过自己的角色；管理员角色里至少保留一个启用的用户（见 {@link RoleAssignments}）；</li>
 *   <li>不能停用、删除自己；</li>
 *   <li>用户会出现在审计日志里，删除是软删除（数据还在，只是不能登录、不再显示）。</li>
 * </ul>
 */
@Service
class UserService {

    static final String ENTITY = "platform.user";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final UserMapper mapper;
    private final JdbcClient jdbc;
    private final RoleAssignments roles;
    private final PasswordService passwords;
    private final LoginAttempts attempts;
    private final AuditLog audit;
    private final JsonMapper json;

    UserService(UserMapper mapper, JdbcClient jdbc, RoleAssignments roles, PasswordService passwords,
                LoginAttempts attempts, AuditLog audit, JsonMapper json) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.roles = roles;
        this.passwords = passwords;
        this.attempts = attempts;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    PageResult<UserView> search(UserSearch search) {
        List<String> where = new ArrayList<>(List.of("not u.deleted"));
        Map<String, Object> params = new LinkedHashMap<>();
        if (StringUtils.hasText(search.keyword())) {
            where.add("(u.username like :kw or lower(u.display_name) like :kw)");
            params.put("kw", "%" + search.keyword().strip().toLowerCase(Locale.ROOT) + "%");
        }
        if (Boolean.TRUE.equals(search.unassigned())) {
            where.add("u.org_unit_id is null");
        } else if (search.orgUnitId() != null) {
            // 选中一个组织时，下级组织的用户也一起显示
            where.add("""
                    u.org_unit_id in (with recursive t as (
                        select id from platform.org_unit where id = :org
                        union all select o.id from platform.org_unit o join t on o.parent_id = t.id)
                    select id from t)""");
            params.put("org", search.orgUnitId());
        }
        if (search.enabled() != null) {
            where.add("u.enabled = :enabled");
            params.put("enabled", search.enabled());
        }
        if (search.roleId() != null) {
            where.add("exists (select 1 from platform.user_role ur where ur.user_id = u.id and ur.role_id = :role)");
            params.put("role", search.roleId());
        }
        // 条件只由上面固定的片段拼成，值全部用参数传入
        String filter = " where " + String.join(" and ", where);
        long total = jdbc.sql("select count(*) from platform.user_account u" + filter).params(params)
                .query(Long.class).single();
        List<UserView> items = query(filter + " order by u.username limit :limit offset :offset",
                withPaging(params, search));
        return new PageResult<>(items, total, search.page(), search.size());
    }

    @Transactional(readOnly = true)
    UserView get(long id) {
        List<UserView> found = query(" where not u.deleted and u.id = :id", Map.of("id", id));
        if (found.isEmpty()) {
            throw BusinessException.notFound("platform.user.notFound", id);
        }
        return found.getFirst();
    }

    @Transactional
    UserView create(CreateUser request) {
        String username = request.username().strip().toLowerCase(Locale.ROOT);
        if (mapper.exists(Wrappers.<User>lambdaQuery().eq(User::getUsername, username))) {
            throw BusinessException.conflict("platform.user.usernameDuplicated", username);
        }
        checkOrg(request.orgUnitId());
        User user = new User();
        user.setUsername(username);
        // 占位值：没有算法前缀，任何密码都对不上；下面马上设置真正的密码
        user.setPasswordHash("!");
        user.setEnabled(true);
        apply(user, request.displayName(), request.orgUnitId(), request.email(), request.phone(), request.remark(),
                request.ext());
        try {
            mapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("platform.user.usernameDuplicated", username);
        }
        passwords.setByAdmin(user.getId(), request.password());
        roles.replace(user.getId(), username, request.roleIds() == null ? List.of() : request.roleIds());
        UserView created = get(user.getId());
        audit.record(ENTITY, created.id(), AuditLog.CREATE, username, Map.of("after", created));
        return created;
    }

    @Transactional
    UserView update(long id, UpdateUser request) {
        User user = load(id);
        if (!user.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        if (!request.enabled() && isSelf(user)) {
            throw new BusinessException("platform.user.cannotDisableSelf");
        }
        if (!Objects.equals(user.getOrgUnitId(), request.orgUnitId())) {
            checkOrg(request.orgUnitId());
        }
        UserView before = get(id);
        user.setEnabled(request.enabled());
        apply(user, request.displayName(), request.orgUnitId(), request.email(), request.phone(), request.remark(),
                request.ext());
        if (mapper.updateById(user) == 0) {
            throw BusinessException.staleVersion();
        }
        roles.replace(id, user.getUsername(), request.roleIds());
        if (!request.enabled()) {
            roles.checkAdminRemains();
        }
        UserView after = get(id);
        audit.record(ENTITY, id, AuditLog.UPDATE, user.getUsername(), Map.of("before", before, "after", after));
        return after;
    }

    @Transactional
    void delete(long id) {
        User user = load(id);
        if (isSelf(user)) {
            throw new BusinessException("platform.user.cannotDeleteSelf");
        }
        UserView before = get(id);
        mapper.deleteById(user);
        roles.checkAdminRemains();
        audit.record(ENTITY, id, AuditLog.DELETE, user.getUsername(), Map.of("before", before));
    }

    /** 管理员重置密码：同时解除锁定；按设置要求用户下次登录先改密码。 */
    @Transactional
    void resetPassword(long id, String password) {
        User user = load(id);
        passwords.setByAdmin(id, password);
        audit.record(ENTITY, id, "RESET_PASSWORD", user.getUsername(), null);
    }

    @Transactional
    void unlock(long id) {
        User user = load(id);
        attempts.unlock(id);
        audit.record(ENTITY, id, "UNLOCK", user.getUsername(), null);
    }

    private List<UserView> query(String filter, Map<String, Object> params) {
        List<UserView> users = jdbc.sql("""
                        select u.id, u.username, u.display_name, u.org_unit_id, o.name as org_name, u.email, u.phone,
                               u.enabled, u.locked_until, u.must_change_password, u.remark, u.ext, u.version,
                               u.updated_by, u.updated_at
                        from platform.user_account u
                        left join platform.org_unit o on o.id = u.org_unit_id""" + filter)
                .params(params)
                .query((rs, n) -> {
                    OffsetDateTime locked = rs.getObject("locked_until", OffsetDateTime.class);
                    return new UserView(rs.getLong("id"), rs.getString("username"), rs.getString("display_name"),
                            (Long) rs.getObject("org_unit_id"), rs.getString("org_name"), rs.getString("email"),
                            rs.getString("phone"), rs.getBoolean("enabled"),
                            locked != null && locked.isAfter(OffsetDateTime.now()) ? locked : null,
                            rs.getBoolean("must_change_password"), List.of(), rs.getString("remark"),
                            parse(rs.getString("ext")), rs.getInt("version"), rs.getString("updated_by"),
                            rs.getObject("updated_at", OffsetDateTime.class));
                })
                .list();
        Map<Long, List<RoleRef>> roleMap = roles.rolesOf(users.stream().map(UserView::id).toList());
        return users.stream().map(u -> new UserView(u.id(), u.username(), u.displayName(), u.orgUnitId(),
                u.orgUnitName(), u.email(), u.phone(), u.enabled(), u.lockedUntil(), u.mustChangePassword(),
                roleMap.getOrDefault(u.id(), List.of()), u.remark(), u.ext(), u.version(), u.updatedBy(),
                u.updatedAt())).toList();
    }

    private Map<String, Object> parse(String text) {
        return text == null ? Map.of() : json.readValue(text, MAP);
    }

    private static Map<String, Object> withPaging(Map<String, Object> params, UserSearch search) {
        Map<String, Object> all = new LinkedHashMap<>(params);
        all.put("limit", search.size());
        all.put("offset", (search.page() - 1L) * search.size());
        return all;
    }

    /** 所属组织可以不填；填的话必须是启用的组织（草稿和停用的组织不能再分配用户）。 */
    private void checkOrg(Long orgUnitId) {
        if (orgUnitId == null) {
            return;
        }
        String status = jdbc.sql("select status from platform.org_unit where id = :id and not deleted")
                .param("id", orgUnitId).query(String.class).optional().orElse(null);
        if (status == null) {
            throw new BusinessException("platform.org.notFound", orgUnitId);
        }
        if (!"ACTIVE".equals(status)) {
            throw new BusinessException("platform.user.orgNotActive");
        }
    }

    private static boolean isSelf(User user) {
        return user.getUsername().equals(CurrentUser.username());
    }

    private User load(long id) {
        User user = mapper.selectById(id);
        if (user == null) {
            throw BusinessException.notFound("platform.user.notFound", id);
        }
        return user;
    }

    private static void apply(User user, String displayName, Long orgUnitId, String email, String phone,
                              String remark, Map<String, Object> ext) {
        user.setDisplayName(displayName.strip());
        user.setOrgUnitId(orgUnitId);
        user.setEmail(StringUtils.hasText(email) ? email.strip() : null);
        user.setPhone(StringUtils.hasText(phone) ? phone.strip() : null);
        user.setRemark(StringUtils.hasText(remark) ? remark.strip() : null);
        user.setExt(ext == null ? Map.of() : ext);
    }
}
