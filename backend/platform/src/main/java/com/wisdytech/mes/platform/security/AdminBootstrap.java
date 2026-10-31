package com.wisdytech.mes.platform.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;

/**
 * 全新安装时创建第一个管理员账号 {@code admin}。已有任何用户时什么都不做。
 * <p>
 * 初始密码取配置 {@code wisdymes.bootstrap.admin-password}；没有配置就随机生成一个，只在启动日志里打印一次。
 * 多个实例同时启动时，只有一个能建成功，其余的忽略重复错误。
 */
@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String ADMIN = "admin";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

    private final UserAccountMapper users;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;
    private final String configuredPassword;

    AdminBootstrap(UserAccountMapper users, PasswordEncoder passwordEncoder, TransactionTemplate transaction,
                   @Value("${wisdymes.bootstrap.admin-password:}") String configuredPassword) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.transaction = transaction;
        this.configuredPassword = configuredPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.selectCount(null) > 0) {
            return;
        }
        boolean generated = configuredPassword.isBlank();
        String password = generated ? randomPassword() : configuredPassword;
        try {
            transaction.executeWithoutResult(status -> {
                UserAccount admin = new UserAccount();
                admin.setUsername(ADMIN);
                admin.setDisplayName("Administrator");
                admin.setPasswordHash(passwordEncoder.encode(password));
                admin.setEnabled(true);
                users.insert(admin);
                users.insertUserRole(admin.getId(), ADMIN);
            });
        } catch (DuplicateKeyException e) {
            return;
        }
        if (generated) {
            log.warn("已创建管理员账号 admin，初始密码：{}　请登录后立即修改。", password);
        } else {
            log.info("已创建管理员账号 admin，初始密码取自配置 wisdymes.bootstrap.admin-password。");
        }
    }

    private static String randomPassword() {
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            password.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return password.toString();
    }
}
