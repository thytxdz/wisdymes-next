package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 物料的权限。在 Controller 上用 {@code @PreAuthorize("hasAuthority('" + READ + "')")} 引用这些常量。
 */
@Configuration(proxyBeanMethods = false)
class MaterialPermissions {

    static final String GROUP = "masterdata.material";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";
    static final String EXPORT = GROUP + ".export";
    static final String IMPORT = GROUP + ".import";

    @Bean
    PermissionGroup materialPermissionGroup() {
        return new PermissionGroup(GROUP, PermissionGroup.STANDARD_ACTIONS);
    }
}
