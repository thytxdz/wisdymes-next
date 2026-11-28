package com.wisdytech.mes.quality.config;

import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.wisdytech.mes.platform.CodeFormat.Segment.date;
import static com.wisdytech.mes.platform.CodeFormat.Segment.serial;
import static com.wisdytech.mes.platform.CodeFormat.Segment.text;

/**
 * 质量管理的权限、编码规则和字典（2026-11-26，第 1 批）：
 * <ul>
 *   <li>冻结单：查看、新建（冻结）、特殊动作"放行"；</li>
 *   <li>不良品处置：查看、特殊动作"处置"（以后接审批流时，审批模板配 0 个节点就和现在一样）；</li>
 *   <li>冻结单号 QH、处置单号 QD；冻结原因、处置原因两个业务字典。</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
public class QualityDeclarations {

    public static final String HOLD = "quality.hold";
    public static final String HOLD_READ = HOLD + ".read";
    public static final String HOLD_CREATE = HOLD + ".create";
    public static final String HOLD_RELEASE = HOLD + ".release";

    public static final String DISPOSITION = "quality.disposition";
    public static final String DISPOSITION_READ = DISPOSITION + ".read";
    public static final String DISPOSITION_DISPOSE = DISPOSITION + ".dispose";

    public static final String HOLD_NO = "quality.holdNo";
    public static final String DISPOSITION_NO = "quality.dispositionNo";
    public static final String HOLD_REASON = "quality.holdReason";
    public static final String DISPOSITION_REASON = "quality.dispositionReason";

    @Bean
    PermissionGroup qualityHoldPermissions() {
        return new PermissionGroup(HOLD, List.of(PermissionGroup.READ, PermissionGroup.CREATE, "release"));
    }

    @Bean
    PermissionGroup qualityDispositionPermissions() {
        return new PermissionGroup(DISPOSITION, List.of(PermissionGroup.READ, "dispose"));
    }

    @Bean
    PermissionGroup qualityCodeRulePermissions() {
        return new PermissionGroup("quality.codeRule", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup qualityDictPermissions() {
        return new PermissionGroup("quality.dict", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    /** 冻结单号，例如 QH2611260001 */
    @Bean
    CodeRule qualityHoldNo() {
        return new CodeRule(HOLD_NO, CodeFormat.of(text("QH"), date("yyMMdd"), serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    /** 不良品处置单号，例如 QD2611260001 */
    @Bean
    CodeRule qualityDispositionNo() {
        return new CodeRule(DISPOSITION_NO,
                CodeFormat.of(text("QD"), date("yyMMdd"), serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    @Bean
    Dictionary qualityHoldReason() {
        return Dictionary.business(HOLD_REASON,
                List.of("INSPECTION_FAIL", "PROCESS_ABNORMAL", "MATERIAL_ABNORMAL", "CUSTOMER_COMPLAINT", "OTHER"));
    }

    @Bean
    Dictionary qualityDispositionReason() {
        return Dictionary.business(DISPOSITION_REASON,
                List.of("WITHIN_TOLERANCE", "CUSTOMER_APPROVED", "NOT_REPAIRABLE", "OVER_REFEED", "OTHER"));
    }
}
