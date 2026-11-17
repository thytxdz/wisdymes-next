package com.wisdytech.mes.platform.role;

import com.wisdytech.mes.platform.PermissionGroup;
import com.wisdytech.mes.platform.role.RoleDtos.AddRoleUsers;
import com.wisdytech.mes.platform.role.RoleDtos.CopyRole;
import com.wisdytech.mes.platform.role.RoleDtos.CreateRole;
import com.wisdytech.mes.platform.role.RoleDtos.RolePermissionsView;
import com.wisdytech.mes.platform.role.RoleDtos.RoleUserView;
import com.wisdytech.mes.platform.role.RoleDtos.RoleView;
import com.wisdytech.mes.platform.role.RoleDtos.UpdateRole;
import com.wisdytech.mes.platform.role.RoleDtos.UpdateRolePermissions;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import com.wisdytech.mes.platform.security.PermissionCatalog.ModuleNode;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色管理接口。业务规则都在 {@link RoleService}。
 */
@RestController
@RequestMapping("/api/platform")
class RoleController {

    static final String GROUP = "platform.role";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    private final RoleService service;
    private final PermissionCatalog catalog;

    RoleController(RoleService service, PermissionCatalog catalog) {
        this.service = service;
        this.catalog = catalog;
    }

    /** 系统里全部权限，按"模块 → 对象 → 动作"组织，名称按用户语言翻译。角色配置权限时用它画勾选树。 */
    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<ModuleNode> permissionTree() {
        return catalog.tree(LocaleContextHolder.getLocale());
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<RoleView> list() {
        return service.list();
    }

    @GetMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    RoleView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    RoleView create(@Valid @RequestBody CreateRole request) {
        return service.create(request);
    }

    @PutMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    RoleView update(@PathVariable long id, @Valid @RequestBody UpdateRole request) {
        return service.update(id, request);
    }

    @DeleteMapping("/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PostMapping("/roles/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    RoleView copy(@PathVariable long id, @Valid @RequestBody CopyRole request) {
        return service.copy(id, request);
    }

    @GetMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('" + READ + "')")
    RolePermissionsView permissions(@PathVariable long id) {
        return service.permissions(id);
    }

    @PutMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    RolePermissionsView updatePermissions(@PathVariable long id, @Valid @RequestBody UpdateRolePermissions request) {
        return service.updatePermissions(id, request.permissions(), request.version());
    }

    @GetMapping("/roles/{id}/users")
    @PreAuthorize("hasAuthority('" + READ + "')")
    List<RoleUserView> users(@PathVariable long id) {
        return service.users(id);
    }

    @PostMapping("/roles/{id}/users")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void addUsers(@PathVariable long id, @Valid @RequestBody AddRoleUsers request) {
        service.addUsers(id, request.userIds());
    }

    @DeleteMapping("/roles/{id}/users/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void removeUser(@PathVariable long id, @PathVariable long userId) {
        service.removeUser(id, userId);
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup rolePermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.CREATE,
                    PermissionGroup.EDIT, PermissionGroup.DELETE));
        }
    }
}
