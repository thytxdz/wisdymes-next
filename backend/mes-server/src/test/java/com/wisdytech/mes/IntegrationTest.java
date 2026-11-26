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
// EIP 接口在测试里也注册（生产环境只有 eip 进程打开），用固定的测试令牌，见 execution/EipApiTests
@SpringBootTest(properties = {"wisdymes.eip.enabled=true", "wisdymes.eip.token=" + IntegrationTest.EIP_TOKEN})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {

    /** 数据库初始化脚本创建的管理员 admin 的默认密码（见 README）。 */
    String ADMIN_PASSWORD = "WisdyMES@2026";

    /** 测试用的 EIP 令牌（请求头 X-EIP-Token） */
    String EIP_TOKEN = "test-eip-token-0123456789";
}
