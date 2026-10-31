package com.wisdytech.mes.platform.security;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * 读取用户和权限，供登录使用。
 */
@Service
class AccountService implements UserDetailsService {

    /** 拥有这个权限的角色，自动获得系统里所有模块声明的全部权限。 */
    static final String ALL_PERMISSIONS = "*";

    private final UserAccountMapper users;
    private final List<PermissionGroup> permissionGroups;

    AccountService(UserAccountMapper users, List<PermissionGroup> permissionGroups) {
        this.users = users;
        this.permissionGroups = permissionGroups;
    }

    @Override
    public SignedInUser loadUserByUsername(String username) {
        UserAccount account = findByUsername(username);
        if (account == null) {
            throw new UsernameNotFoundException(username);
        }
        return new SignedInUser(account.getId(), account.getUsername(), account.getPasswordHash(),
                Boolean.TRUE.equals(account.getEnabled()), Boolean.TRUE.equals(account.getMustChangePassword()),
                permissionsOf(account.getId()));
    }

    UserAccount findByUsername(String username) {
        return users.selectOne(Wrappers.<UserAccount>lambdaQuery()
                .eq(UserAccount::getUsername, normalize(username)));
    }

    /** 用户名一律存成小写，登录时不区分大小写。 */
    static String normalize(String username) {
        return username == null ? null : username.strip().toLowerCase(Locale.ROOT);
    }

    UserAccount findById(long id) {
        return users.selectById(id);
    }

    /** 系统里所有模块声明的权限编码，按字母排序。 */
    Set<String> allPermissions() {
        Set<String> all = new TreeSet<>();
        permissionGroups.forEach(group -> all.addAll(group.permissions()));
        return all;
    }

    private Set<String> permissionsOf(long userId) {
        Set<String> granted = new HashSet<>(users.selectPermissions(userId));
        if (granted.remove(ALL_PERMISSIONS)) {
            granted.addAll(allPermissions());
        }
        return granted;
    }
}
