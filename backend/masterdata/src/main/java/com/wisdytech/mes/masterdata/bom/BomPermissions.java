package com.wisdytech.mes.masterdata.bom;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * BOM 的权限。Excel 导入导出、ERP 同步以后再做。
 */
@Configuration(proxyBeanMethods = false)
class BomPermissions {

    static final String GROUP = "masterdata.bom";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup bomPermissionGroup() {
        return new PermissionGroup(GROUP, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE));
    }
}
