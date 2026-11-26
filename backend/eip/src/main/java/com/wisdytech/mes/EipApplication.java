package com.wisdytech.mes;

import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;

/**
 * 执行程序 eip（第 5.1 节）：设备进出站。和 mes-server 同一个仓库、同一个版本、同一个数据库，单独一个进程，
 * 只为了把产线的负载和管理端隔离开（mes-server 挂了产线照样能过站，第 6.4 节 L1）。
 * <p>
 * 数据库迁移只由 mes-server 执行；eip 启动时只校验（数据库版本和程序对不上就不启动），不会去改表结构。
 * 所以升级时先启动 mes-server，再启动 eip。
 */
@SpringBootApplication
public class EipApplication {

    public static void main(String[] args) {
        SpringApplication.run(EipApplication.class, args);
    }

    @Bean
    FlywayMigrationStrategy validateOnly() {
        return Flyway::validate;
    }
}
