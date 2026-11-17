package com.wisdytech.mes.platform.security;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 读取用户和权限，供登录和每次请求刷新权限使用。
 */
@Service
class AccountService implements UserDetailsService {

    private final UserAccountMapper users;
    private final PermissionCatalog catalog;

    AccountService(UserAccountMapper users, PermissionCatalog catalog) {
        this.users = users;
        this.catalog = catalog;
    }

    @Override
    public SignedInUser loadUserByUsername(String username) {
        UserAccount account = findByUsername(username);
        if (account == null) {
            throw new UsernameNotFoundException(username);
        }
        return signedIn(account, account.getPasswordHash());
    }

    /**
     * 每次请求都按数据库里的最新情况重新确定用户的权限（权限修改立即生效，多个实例之间也一致）。
     *
     * @return 用户已删除或已停用时返回 null
     */
    SignedInUser reload(long userId) {
        UserAccount account = findById(userId);
        if (account == null || !Boolean.TRUE.equals(account.getEnabled())) {
            return null;
        }
        return signedIn(account, null);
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

    private SignedInUser signedIn(UserAccount account, String passwordHash) {
        return new SignedInUser(account.getId(), account.getUsername(), passwordHash,
                Boolean.TRUE.equals(account.getEnabled()), Boolean.TRUE.equals(account.getMustChangePassword()),
                permissionsOf(account.getId()));
    }

    private Set<String> permissionsOf(long userId) {
        Set<String> granted = new HashSet<>(users.selectPermissions(userId));
        if (granted.remove(PermissionCatalog.ALL)) {
            granted.addAll(catalog.all());
        }
        // 角色里可能残留已经不存在的权限（例如卸载了某个模块），只保留系统里声明过的
        granted.retainAll(catalog.all());
        return granted;
    }
}
