package com.wisdytech.mes;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 集成测试统一用这个注解：完整启动 mes-server，连接 Testcontainers 启动的真实 PostgreSQL。
 * 所有测试类配置相同，所以只启动一次，测试之间用不同的数据（例如随机编码）互不干扰。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {

    /** 数据库初始化脚本创建的管理员 admin 的默认密码（见 README）。 */
    String ADMIN_PASSWORD = "WisdyMES@2026";
}
