package com.wisdytech.mes.platform.security;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.util.Collection;
import java.util.Set;

/**
 * 登录后存进会话的用户信息。会话保存在数据库里（第 5.1 节 C16），所以这个类必须能序列化。
 * <p>
 * 会话里存的是登录时的权限；每个请求开始时由 {@link PermissionRefreshFilter} 按数据库最新情况替换，
 * 所以改了角色的权限立即生效，不用重新登录。
 */
final class SignedInUser implements UserDetails, CredentialsContainer {

    @Serial
    private static final long serialVersionUID = 1L;

    private final long id;
    private final String username;
    private String passwordHash;
    private final boolean enabled;
    private final boolean mustChangePassword;
    private final Set<String> permissions;

    SignedInUser(long id, String username, String passwordHash, boolean enabled, boolean mustChangePassword,
                 Set<String> permissions) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.enabled = enabled;
        this.mustChangePassword = mustChangePassword;
        this.permissions = Set.copyOf(permissions);
    }

    long id() {
        return id;
    }

    boolean mustChangePassword() {
        return mustChangePassword;
    }

    /** 改完密码后放回会话里的新身份，权限不变。 */
    SignedInUser passwordChanged() {
        return new SignedInUser(id, username, null, enabled, false, permissions);
    }

    Set<String> permissions() {
        return permissions;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return permissions.stream().map(SimpleGrantedAuthority::new).toList();
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }
}
