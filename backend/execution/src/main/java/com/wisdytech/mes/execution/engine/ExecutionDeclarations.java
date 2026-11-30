package com.wisdytech.mes.execution.engine;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 生产执行的权限（2026-11-25）。工位终端只有一个特殊动作"使用"：能登录人员、进站、出站、看工位上的在制品和记录。
 * 工位终端里"激活批次"用的是生产管理的激活权限。
 */
@Configuration(proxyBeanMethods = false)
public class ExecutionDeclarations {

    public static final String TERMINAL = "execution.terminal";
    public static final String TERMINAL_USE = TERMINAL + ".use";

    @Bean
    PermissionGroup executionTerminalPermissions() {
        return new PermissionGroup(TERMINAL, List.of("use"));
    }

    /** 产品全流程追溯（2026-11-29）：只读 */
    public static final String TRACE = "execution.trace";

    @Bean
    PermissionGroup executionTracePermissions() {
        return new PermissionGroup(TRACE, List.of(PermissionGroup.READ));
    }
}
