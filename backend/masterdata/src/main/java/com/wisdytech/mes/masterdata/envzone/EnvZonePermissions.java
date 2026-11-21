package com.wisdytech.mes.masterdata.envzone;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 区域（环境区）的权限。调整区域覆盖的工位用"编辑"权限。
 */
@Configuration(proxyBeanMethods = false)
class EnvZonePermissions {

    static final String GROUP = "masterdata.envZone";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup envZonePermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }
}
