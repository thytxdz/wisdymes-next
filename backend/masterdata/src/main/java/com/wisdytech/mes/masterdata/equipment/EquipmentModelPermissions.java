package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 设备型号的权限。
 */
@Configuration(proxyBeanMethods = false)
class EquipmentModelPermissions {

    static final String GROUP = "masterdata.equipmentModel";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup equipmentModelPermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }
}
