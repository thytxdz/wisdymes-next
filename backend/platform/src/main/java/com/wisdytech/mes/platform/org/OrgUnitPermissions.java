package com.wisdytech.mes.platform.org;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 组织架构的权限。
 */
@Configuration(proxyBeanMethods = false)
class OrgUnitPermissions {

    static final String GROUP = "platform.org";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup orgUnitPermissionGroup() {
        return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }
}
