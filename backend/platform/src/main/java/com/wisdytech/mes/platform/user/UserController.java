package com.wisdytech.mes.platform.user;

import com.wisdytech.mes.platform.PageResult;
import com.wisdytech.mes.platform.PermissionGroup;
import com.wisdytech.mes.platform.user.UserDtos.CreateUser;
import com.wisdytech.mes.platform.user.UserDtos.ResetPassword;
import com.wisdytech.mes.platform.user.UserDtos.UpdateUser;
import com.wisdytech.mes.platform.user.UserDtos.UserSearch;
import com.wisdytech.mes.platform.user.UserDtos.UserView;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口。业务规则都在 {@link UserService}。
 */
@RestController
@RequestMapping("/api/platform/users")
class UserController {

    static final String GROUP = "platform.user";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";
    /** 重置密码是特殊动作 */
    static final String RESET_PASSWORD = GROUP + ".resetPassword";

    private final UserService service;

    UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + READ + "')")
    PageResult<UserView> search(@Valid @ParameterObject @ModelAttribute UserSearch search) {
        return service.search(search);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + READ + "')")
    UserView get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + CREATE + "')")
    UserView create(@Valid @RequestBody CreateUser request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    UserView update(@PathVariable long id, @Valid @RequestBody UpdateUser request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + DELETE + "')")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RESET_PASSWORD + "')")
    void resetPassword(@PathVariable long id, @Valid @RequestBody ResetPassword request) {
        service.resetPassword(id, request.password());
    }

    /** 解除"连续输错密码"的锁定。 */
    @PostMapping("/{id}/unlock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + EDIT + "')")
    void unlock(@PathVariable long id) {
        service.unlock(id);
    }

    @Configuration(proxyBeanMethods = false)
    static class Permissions {
        @Bean
        PermissionGroup userPermissionGroup() {
            return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.CREATE,
                    PermissionGroup.EDIT, PermissionGroup.DELETE, "resetPassword"));
        }
    }
}
