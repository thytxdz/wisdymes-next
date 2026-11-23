package com.wisdytech.mes.masterdata.equipment;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 设备台账的权限和字典。
 */
@Configuration(proxyBeanMethods = false)
class EquipmentPermissions {

    static final String GROUP = "masterdata.equipment";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";
    static final String EXPORT = GROUP + ".export";
    static final String IMPORT = GROUP + ".import";

    static final String CATEGORY = "masterdata.equipmentCategory";
    static final String ASSET_STATUS = "masterdata.assetStatus";
    static final String GRADE = "masterdata.equipmentGrade";
    static final String ALARM_LEVEL = "masterdata.alarmLevel";

    @Bean
    PermissionGroup equipmentPermissionGroup() {
        return new PermissionGroup(GROUP, PermissionGroup.STANDARD_ACTIONS);
    }

    /** 设备类别、资产状态、告警级别决定程序怎么处理，是系统字典：客户只能改显示名称。 */
    @Bean
    Dictionary equipmentCategoryDictionary() {
        return system(CATEGORY, EquipmentCategory.values());
    }

    @Bean
    Dictionary assetStatusDictionary() {
        return system(ASSET_STATUS, AssetStatus.values());
    }

    @Bean
    Dictionary alarmLevelDictionary() {
        return system(ALARM_LEVEL, AlarmLevel.values());
    }

    /** 设备等级只用来分类和统计，客户可以自己加，是业务字典。 */
    @Bean
    Dictionary equipmentGradeDictionary() {
        return Dictionary.business(GRADE, List.of("KEY", "GENERAL", "SPECIAL"));
    }

    private static Dictionary system(String code, Enum<?>[] values) {
        return Dictionary.system(code, Arrays.stream(values).map(Enum::name).toList());
    }
}
