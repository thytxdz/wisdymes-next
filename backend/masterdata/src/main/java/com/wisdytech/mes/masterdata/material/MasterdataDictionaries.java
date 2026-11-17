package com.wisdytech.mes.masterdata.material;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 主数据模块的字典。物料类型驱动程序逻辑，是系统字典：值由代码（{@link MaterialType}）决定，
 * 客户只能在"字典配置"里改显示名称，所有显示物料类型的地方（页面、Excel）都会跟着变。
 */
@Configuration(proxyBeanMethods = false)
class MasterdataDictionaries {

    static final String MATERIAL_TYPE = "masterdata.materialType";

    @Bean
    Dictionary materialTypeDictionary() {
        return Dictionary.system(MATERIAL_TYPE, Arrays.stream(MaterialType.values()).map(Enum::name).toList());
    }

    /** 主数据模块的字典权限：查看 / 修改显示名称和业务字典的值。 */
    @Bean
    PermissionGroup masterdataDictPermissionGroup() {
        return new PermissionGroup("masterdata.dict", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }
}
