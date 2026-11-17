package com.wisdytech.mes;

import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 只在测试里存在的声明：一个业务字典、一条编码规则，用来测试字典配置和编码规则框架
 * （正式代码里暂时还没有业务字典和编码规则，等迁移到具体业务时再加）。名称写在 test 资源的 i18n/test 里。
 */
@Configuration(proxyBeanMethods = false)
public class TestDeclarations {

    public static final String REASON_DICT = "test.reason";

    @Bean
    Dictionary testReasonDictionary() {
        return Dictionary.business(REASON_DICT);
    }

    public static final String INSPECTION_RULE = "test.inspectionNo";

    /** 检验单号：QMS-生产日-4 位流水号（每天归零），早上 7 点换日 */
    @Bean
    CodeRule testInspectionRule() {
        return new CodeRule(INSPECTION_RULE, new CodeFormat("07:00", List.of(
                CodeFormat.Segment.text("QMS").withSeparator("-"),
                CodeFormat.Segment.date("yyyyMMdd").withSeparator("-"),
                CodeFormat.Segment.serial(4, 1, CodeFormat.Reset.DAILY))));
    }

    @Bean
    PermissionGroup testCodeRulePermissionGroup() {
        return new PermissionGroup("test.codeRule", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup testDictPermissionGroup() {
        return new PermissionGroup("test.dict", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }
}
