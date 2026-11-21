package com.wisdytech.mes.masterdata.route;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 工艺流程的权限。Excel 导入导出以后再做，所以暂时没有导入、导出权限。
 */
@Configuration(proxyBeanMethods = false)
class RoutePermissions {

    static final String GROUP = "masterdata.route";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup routePermissionGroup() {
        return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE));
    }
}
