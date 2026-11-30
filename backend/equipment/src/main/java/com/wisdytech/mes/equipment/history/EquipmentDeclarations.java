package com.wisdytech.mes.equipment.history;

import com.wisdytech.mes.platform.CodeFormat;
import com.wisdytech.mes.platform.CodeRule;
import com.wisdytech.mes.platform.ConfigGroup;
import com.wisdytech.mes.platform.ConfigItem;
import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static com.wisdytech.mes.platform.CodeFormat.Segment.date;
import static com.wisdytech.mes.platform.CodeFormat.Segment.serial;
import static com.wisdytech.mes.platform.CodeFormat.Segment.text;

/**
 * 设备运维的权限、编码规则、字典和配置（2026-11-26）。
 */
@Configuration(proxyBeanMethods = false)
public class EquipmentDeclarations {

    public static final String TOOLING = "equipment.tooling";
    public static final String TOOLING_READ = TOOLING + ".read";
    public static final String TOOLING_CREATE = TOOLING + ".create";
    public static final String TOOLING_EDIT = TOOLING + ".edit";
    public static final String TOOLING_DELETE = TOOLING + ".delete";
    /** 装上、拆下、更换 */
    public static final String TOOLING_INSTALL = TOOLING + ".install";
    public static final String TOOLING_SCRAP = TOOLING + ".scrap";

    public static final String POSITION = "equipment.toolingPosition";
    public static final String POSITION_READ = POSITION + ".read";
    public static final String POSITION_EDIT = POSITION + ".edit";

    public static final String PLAN = "equipment.carePlan";
    public static final String PLAN_READ = PLAN + ".read";
    public static final String PLAN_CREATE = PLAN + ".create";
    public static final String PLAN_EDIT = PLAN + ".edit";
    public static final String PLAN_DELETE = PLAN + ".delete";

    public static final String TASK = "equipment.careTask";
    public static final String TASK_READ = TASK + ".read";
    public static final String TASK_EXECUTE = TASK + ".execute";
    public static final String TASK_CONFIRM = TASK + ".confirm";
    public static final String TASK_CANCEL = TASK + ".cancel";
    /** 立即生成任务（平时由定时任务生成） */
    public static final String TASK_GENERATE = TASK + ".generate";

    public static final String REPAIR = "equipment.repair";
    public static final String REPAIR_READ = REPAIR + ".read";
    /** 报修 */
    public static final String REPAIR_CREATE = REPAIR + ".create";
    /** 接单、委外、返回、维修完成 */
    public static final String REPAIR_HANDLE = REPAIR + ".handle";
    public static final String REPAIR_CONFIRM = REPAIR + ".confirm";
    public static final String REPAIR_CANCEL = REPAIR + ".cancel";

    public static final String HISTORY_READ = "equipment.assetEvent.read";

    /** 停机记录（2026-11-29）：create / edit / delete 只对人工补录的记录；classify 选原因、转维修 */
    public static final String DOWNTIME = "equipment.downtime";
    public static final String DOWNTIME_READ = DOWNTIME + ".read";
    public static final String DOWNTIME_CREATE = DOWNTIME + ".create";
    public static final String DOWNTIME_EDIT = DOWNTIME + ".edit";
    public static final String DOWNTIME_DELETE = DOWNTIME + ".delete";
    public static final String DOWNTIME_CLASSIFY = DOWNTIME + ".classify";

    public static final String REASON = "equipment.downtimeReason";
    public static final String REASON_READ = REASON + ".read";
    public static final String REASON_CREATE = REASON + ".create";
    public static final String REASON_EDIT = REASON + ".edit";

    /** 设备状态看板 */
    public static final String RUN_STATE_READ = "equipment.runState.read";

    public static final String CARE_TASK_NO = "equipment.careTaskNo";
    public static final String REPAIR_NO = "equipment.repairNo";
    public static final String MAINTENANCE_LEVEL = "equipment.maintenanceLevel";
    public static final String FAULT_CAUSE = "equipment.faultCause";

    public static final String CONFIG = "equipment.config";
    public static final String CONFIG_GROUP = "equipment.care";
    /** 合并窗口（天）：同一台设备到期日相差不超过这么多天的计划合成一个任务；也是提前生成任务的天数 */
    public static final String MERGE_WINDOW_DAYS = "equipment.care.mergeWindowDays";
    public static final String DOWNTIME_CONFIG_GROUP = "equipment.downtime";
    /** 短停阈值（秒）：比它短的停机自动归为"短停" */
    public static final String SHORT_STOP_SECONDS = "equipment.downtime.shortStopSeconds";
    /** 心跳超时（秒）：这么久没收到设备状态就改为"通讯中断" */
    public static final String HEARTBEAT_TIMEOUT_SECONDS = "equipment.downtime.heartbeatTimeoutSeconds";

    @Bean
    PermissionGroup equipmentToolingPermissions() {
        return new PermissionGroup(TOOLING, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE, "install", "scrap"));
    }

    @Bean
    PermissionGroup equipmentToolingPositionPermissions() {
        return new PermissionGroup(POSITION, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup equipmentCarePlanPermissions() {
        return new PermissionGroup(PLAN, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE));
    }

    @Bean
    PermissionGroup equipmentCareTaskPermissions() {
        return new PermissionGroup(TASK, List.of(PermissionGroup.READ, "execute", "confirm", "cancel", "generate"));
    }

    @Bean
    PermissionGroup equipmentRepairPermissions() {
        return new PermissionGroup(REPAIR, List.of(PermissionGroup.READ, PermissionGroup.CREATE, "handle", "confirm",
                "cancel"));
    }

    @Bean
    PermissionGroup equipmentAssetEventPermissions() {
        return new PermissionGroup("equipment.assetEvent", List.of(PermissionGroup.READ));
    }

    @Bean
    PermissionGroup equipmentDowntimePermissions() {
        return new PermissionGroup(DOWNTIME, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE, "classify"));
    }

    @Bean
    PermissionGroup equipmentDowntimeReasonPermissions() {
        return new PermissionGroup(REASON, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup equipmentRunStatePermissions() {
        return new PermissionGroup("equipment.runState", List.of(PermissionGroup.READ));
    }

    @Bean
    PermissionGroup equipmentCodeRulePermissions() {
        return new PermissionGroup("equipment.codeRule", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup equipmentDictPermissions() {
        return new PermissionGroup("equipment.dict", List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup equipmentConfigPermissions() {
        return new PermissionGroup(CONFIG, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    /** 点检 / 保养 / 校验任务号，例如 CT2611260001 */
    @Bean
    CodeRule equipmentCareTaskNo() {
        return new CodeRule(CARE_TASK_NO, CodeFormat.of(text("CT"), date("yyMMdd"),
                serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    /** 维修工单号，例如 RO2611260001 */
    @Bean
    CodeRule equipmentRepairNo() {
        return new CodeRule(REPAIR_NO, CodeFormat.of(text("RO"), date("yyMMdd"),
                serial(4, 1, CodeFormat.Reset.DAILY)));
    }

    /** 保养级别：全厂统一，表示深度 / 执行人（1 级操作工、2 级维修工、3 级大修 / 委外），和周期无关 */
    @Bean
    Dictionary equipmentMaintenanceLevel() {
        return Dictionary.business(MAINTENANCE_LEVEL, List.of("L1", "L2", "L3"));
    }

    /** 故障原因分类 */
    @Bean
    Dictionary equipmentFaultCause() {
        return Dictionary.business(FAULT_CAUSE,
                List.of("MECHANICAL", "ELECTRICAL", "PNEUMATIC", "SOFTWARE", "OPERATION", "MATERIAL", "OTHER"));
    }

    @Bean
    ConfigGroup equipmentCareConfig() {
        return new ConfigGroup(CONFIG_GROUP, CONFIG, false, List.of(
                ConfigItem.integer(MERGE_WINDOW_DAYS, "task", 7, 0, 30)), ConfigGroup.NO_RULES);
    }

    @Bean
    ConfigGroup equipmentDowntimeConfig() {
        return new ConfigGroup(DOWNTIME_CONFIG_GROUP, CONFIG, false, List.of(
                ConfigItem.integer(SHORT_STOP_SECONDS, "downtime", 300, 0, 3600),
                ConfigItem.integer(HEARTBEAT_TIMEOUT_SECONDS, "downtime", 120, 30, 3600)), ConfigGroup.NO_RULES);
    }
}
