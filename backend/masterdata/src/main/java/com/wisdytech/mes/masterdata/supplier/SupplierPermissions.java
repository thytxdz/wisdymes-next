package com.wisdytech.mes.masterdata.supplier;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 供应商的权限和字典。
 */
@Configuration(proxyBeanMethods = false)
class SupplierPermissions {

    static final String GROUP = "masterdata.supplier";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    static final String SUPPLIER_TYPE = "masterdata.supplierType";

    @Bean
    PermissionGroup supplierPermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }

    /** 供应商类型决定"哪里能选这个供应商"，是系统字典（2026-11-18 决策），客户只能改显示名称。 */
    @Bean
    Dictionary supplierTypeDictionary() {
        return Dictionary.system(SUPPLIER_TYPE, Arrays.stream(SupplierType.values()).map(Enum::name).toList());
    }
}
