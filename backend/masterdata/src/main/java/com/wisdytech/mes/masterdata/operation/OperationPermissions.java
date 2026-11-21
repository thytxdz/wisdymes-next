package com.wisdytech.mes.masterdata.operation;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;

/**
 * 工序的权限和字典。
 */
@Configuration(proxyBeanMethods = false)
class OperationPermissions {

    static final String GROUP = "masterdata.operation";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";
    static final String EXPORT = GROUP + ".export";
    static final String IMPORT = GROUP + ".import";

    static final String POLARITY = "masterdata.polarity";
    static final String PARAM_TYPE = "masterdata.paramType";
    static final String DATA_TYPE = "masterdata.paramDataType";
    static final String SOURCE = "masterdata.paramSource";
    static final String COLLECT_MODE = "masterdata.paramCollectMode";
    static final String UNIT = "masterdata.paramUnit";

    /** 参数单位的初始值（业务字典，客户可以自己加）。编码只能用字母，显示名称才是符号，例如 DEG_C 显示 ℃。 */
    static final List<String> INITIAL_UNITS = List.of("DEG_C", "V", "MV", "A", "MA", "OHM", "MOHM", "MPA", "KPA", "PA",
            "N", "KN", "G", "KG", "G_M2", "UM", "MM", "M", "M_MIN", "MM_S", "PCT", "S", "MIN", "H", "W", "KW", "J",
            "AH", "MAH", "RPM", "ML", "G_CM3", "PPM", "CP");

    @Bean
    PermissionGroup operationPermissionGroup() {
        return new PermissionGroup(GROUP, PermissionGroup.STANDARD_ACTIONS);
    }

    @Bean
    Dictionary polarityDictionary() {
        return system(POLARITY, Polarity.values());
    }

    /** 参数类型、数据类型、数据来源、采集方式决定程序怎么处理参数，都是系统字典：客户只能改显示名称。 */
    @Bean
    Dictionary paramTypeDictionary() {
        return system(PARAM_TYPE, ParamType.values());
    }

    @Bean
    Dictionary paramDataTypeDictionary() {
        return system(DATA_TYPE, ParamDataType.values());
    }

    @Bean
    Dictionary paramSourceDictionary() {
        return system(SOURCE, ParamSource.values());
    }

    @Bean
    Dictionary paramCollectModeDictionary() {
        return system(COLLECT_MODE, CollectMode.values());
    }

    /** 参数单位只用来显示和统一写法，不换算，所以不用计量单位主数据，做成业务字典（2026-11-19 决策）。 */
    @Bean
    Dictionary paramUnitDictionary() {
        return Dictionary.business(UNIT, INITIAL_UNITS);
    }

    private static Dictionary system(String code, Enum<?>[] values) {
        return Dictionary.system(code, Arrays.stream(values).map(Enum::name).toList());
    }
}
