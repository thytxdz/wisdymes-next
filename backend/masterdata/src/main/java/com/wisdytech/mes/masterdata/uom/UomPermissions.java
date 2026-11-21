package com.wisdytech.mes.masterdata.uom;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 计量单位的权限和字典。
 */
@Configuration(proxyBeanMethods = false)
class UomPermissions {

    static final String GROUP = "masterdata.uom";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    static final String CATEGORY = "masterdata.uomCategory";

    @Bean
    PermissionGroup uomPermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }

    /** 单位类别决定能不能自动换算，是系统字典：客户只能改显示名称。 */
    @Bean
    Dictionary uomCategoryDictionary() {
        return Dictionary.system(CATEGORY, Arrays.stream(UomCategory.values()).map(Enum::name).toList());
    }
}
