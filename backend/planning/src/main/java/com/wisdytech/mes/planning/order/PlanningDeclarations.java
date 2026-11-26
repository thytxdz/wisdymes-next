package com.wisdytech.mes.planning.order;

import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.ConfigGroup;
import com.wisdytech.mes.platform.ConfigItem;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.wisdytech.mes.platform.CodeFormat.Segment.date;
import static com.wisdytech.mes.platform.CodeFormat.Segment.serial;
import static com.wisdytech.mes.platform.CodeFormat.Segment.text;

/**
 * 计划管理的权限、编码规则和系统配置（2026-11-24 决策）。
 * <p>
 * 特殊动作每个都是独立权限：下达、撤回、完工（订单、单独的工单）；下达、撤回、暂停 / 继续、完工、裂变（批次）。
 */
@Configuration(proxyBeanMethods = false)
public class PlanningDeclarations {

    public static final String ORDER = "planning.order";
    public static final String ORDER_READ = ORDER + ".read";
    public static final String ORDER_CREATE = ORDER + ".create";
    public static final String ORDER_EDIT = ORDER + ".edit";
    public static final String ORDER_DELETE = ORDER + ".delete";
    public static final String ORDER_RELEASE = ORDER + ".release";
    public static final String ORDER_WITHDRAW = ORDER + ".withdraw";
    public static final String ORDER_COMPLETE = ORDER + ".complete";

    public static final String WORK_ORDER = "planning.workOrder";
    public static final String WORK_ORDER_READ = WORK_ORDER + ".read";
    public static final String WORK_ORDER_CREATE = WORK_ORDER + ".create";
    public static final String WORK_ORDER_EDIT = WORK_ORDER + ".edit";
    public static final String WORK_ORDER_DELETE = WORK_ORDER + ".delete";
    public static final String WORK_ORDER_RELEASE = WORK_ORDER + ".release";
    public static final String WORK_ORDER_WITHDRAW = WORK_ORDER + ".withdraw";
    public static final String WORK_ORDER_COMPLETE = WORK_ORDER + ".complete";

    public static final String BATCH = "planning.batch";
    public static final String BATCH_READ = BATCH + ".read";
    public static final String BATCH_CREATE = BATCH + ".create";
    public static final String BATCH_EDIT = BATCH + ".edit";
    public static final String BATCH_DELETE = BATCH + ".delete";
    public static final String BATCH_RELEASE = BATCH + ".release";
    public static final String BATCH_WITHDRAW = BATCH + ".withdraw";
    public static final String BATCH_PAUSE = BATCH + ".pause";
    public static final String BATCH_COMPLETE = BATCH + ".complete";
    public static final String BATCH_SPLIT = BATCH + ".split";

    public static final String ORDER_NO = "planning.orderNo";
    public static final String WORK_ORDER_NO = "planning.workOrderNo";
    public static final String BATCH_NO = "planning.batchNo";

    public static final String CONFIG = "planning.config";
    public static final String CONFIG_GROUP = "planning.plan";
    /** 批次计划数量合计最多可以超过订单数量百分之几（2026-11-24 决策：默认不允许超） */
    public static final String BATCH_OVER_PERCENT = CONFIG_GROUP + ".batchOverPercent";
    /** 分批方式（全局）：SINGLE 整单一批 / MANUAL 手动分批。订单、工单下达时读取并记在单据上，之后改配置不影响已下达的单据 */
    public static final String BATCH_MODE = CONFIG_GROUP + ".batchMode";

    @Bean
    PermissionGroup productionOrderPermissions() {
        return new PermissionGroup(ORDER, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE, "release", "withdraw", "complete"));
    }

    @Bean
    PermissionGroup productionWorkOrderPermissions() {
        return new PermissionGroup(WORK_ORDER, List.of(PermissionGroup.READ, PermissionGroup.CREATE,
                PermissionGroup.EDIT, PermissionGroup.DELETE, "release", "withdraw", "complete"));
    }

    @Bean
    PermissionGroup productionBatchPermissions() {
        return new PermissionGroup(BATCH, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE, "release", "withdraw", "pause", "complete", "split"));
    }

    @Bean
    PermissionGroup productionCodeRulePermissions() {
        return new PermissionGroup("planning.codeRule", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup productionConfigPermissions() {
        return new PermissionGroup(CONFIG, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    /** MES 新建订单时的订单号（ERP 下发的用 ERP 订单号），例如 PO2611240001 */
    @Bean
    CodeRule productionOrderNo() {
        return new CodeRule(ORDER_NO, CodeFormat.of(text("PO"), date("yyMMdd"),
                serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    /** 单独新建工单（不属于订单）时的工单号；订单拆出来的工单是"订单号-序号" */
    @Bean
    CodeRule productionWorkOrderNo() {
        return new CodeRule(WORK_ORDER_NO, CodeFormat.of(text("WO"), date("yyMMdd"),
                serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    /** 批次号，例如 B2611240001；裂变批次是"父批次号-序号" */
    @Bean
    CodeRule productionBatchNo() {
        return new CodeRule(BATCH_NO, CodeFormat.of(text("B"), date("yyMMdd"),
                serial(3, 1, CodeFormat.Reset.DAILY)));
    }

    @Bean
    ConfigGroup productionPlanConfig() {
        return new ConfigGroup(CONFIG_GROUP, CONFIG, false, List.of(
                ConfigItem.option(BATCH_MODE, "batch", "SINGLE", List.of("SINGLE", "MANUAL")),
                ConfigItem.integer(BATCH_OVER_PERCENT, "batch", 0, 0, 100)), ConfigGroup.NO_RULES);
    }
}
