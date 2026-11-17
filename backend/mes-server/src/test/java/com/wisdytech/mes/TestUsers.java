package com.wisdytech.mes;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

/**
 * 测试里直接在数据库建用户和角色（不经过用户管理接口），用来测试登录、权限这些流程。
 */
public final class TestUsers {

    private TestUsers() {
    }

    /** 建一个随机用户名的用户，不需要改密码。 */
    public static String create(JdbcClient jdbc, PasswordEncoder encoder, String password) {
        String username = "u" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("""
                        insert into platform.user_account (username, display_name, password_hash,
                            created_by, created_at, updated_by, updated_at)
                        values (:u, :u, :hash, 'test', now(), 'test', now())""")
                .param("u", username).param("hash", encoder.encode(password)).update();
        return username;
    }

    public static long idOf(JdbcClient jdbc, String username) {
        return jdbc.sql("select id from platform.user_account where username = :u and not deleted")
                .param("u", username).query(Long.class).single();
    }

    /** 建一个角色并授予这些权限，返回角色 ID。 */
    public static long role(JdbcClient jdbc, String... permissions) {
        String code = "r" + UUID.randomUUID().toString().substring(0, 8);
        long id = jdbc.sql("""
                        insert into platform.role (code, name, created_by, created_at, updated_by, updated_at)
                        values (:c, :c, 'test', now(), 'test', now()) returning id""")
                .param("c", code).query(Long.class).single();
        for (String permission : permissions) {
            jdbc.sql("insert into platform.role_permission (role_id, permission) values (:id, :p)")
                    .param("id", id).param("p", permission).update();
        }
        return id;
    }

    public static void grant(JdbcClient jdbc, String username, long roleId) {
        jdbc.sql("insert into platform.user_role (user_id, role_id) values (:u, :r)")
                .param("u", idOf(jdbc, username)).param("r", roleId).update();
    }

    /** 改一个系统配置的值（测试结束后用 {@link #resetConfig} 恢复）。 */
    public static void setConfig(JdbcClient jdbc, String key, Object value) {
        jdbc.sql("""
                        insert into platform.config_value (config_key, value, created_by, created_at, updated_by, updated_at)
                        values (:k, cast(:v as jsonb), 'test', now(), 'test', now())
                        on conflict (config_key) do update set value = excluded.value""")
                .param("k", key).param("v", "{\"v\":" + (value instanceof String ? "\"" + value + "\"" : value) + "}")
                .update();
    }

    public static void resetConfig(JdbcClient jdbc, String keyPrefix) {
        jdbc.sql("delete from platform.config_value where config_key like :p").param("p", keyPrefix + "%").update();
    }
}
