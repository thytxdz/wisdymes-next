package com.wisdytech.mes.masterdata.plant;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 工厂结构的权限和字典。厂区、工段、产线、工位、车间共用一组权限（"工厂结构"）。
 */
@Configuration(proxyBeanMethods = false)
class PlantPermissions {

    static final String GROUP = "masterdata.plant";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    static final String LINE_TYPE = "masterdata.lineType";

    @Bean
    PermissionGroup plantPermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }

    /** 产线类型驱动程序逻辑（试制线的替代料规则），是系统字典：客户只能改显示名称。 */
    @Bean
    Dictionary lineTypeDictionary() {
        return Dictionary.system(LINE_TYPE, Arrays.stream(LineType.values()).map(Enum::name).toList());
    }
}
