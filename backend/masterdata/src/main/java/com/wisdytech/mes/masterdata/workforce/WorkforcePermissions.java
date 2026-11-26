package com.wisdytech.mes.masterdata.workforce;

import com.wisdytech.mes.platform.Dictionary;
import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 人员与班组的权限和字典（2026-11-22 决策）：班次、班组、人员（含资质）、排班各一组权限。
 */
@Configuration(proxyBeanMethods = false)
class WorkforcePermissions {

    static final String SHIFT = "masterdata.shift";
    static final String SHIFT_READ = SHIFT + ".read";
    static final String SHIFT_EDIT = SHIFT + ".edit";

    static final String TEAM = "masterdata.team";
    static final String TEAM_READ = TEAM + ".read";
    static final String TEAM_CREATE = TEAM + ".create";
    static final String TEAM_EDIT = TEAM + ".edit";
    static final String TEAM_DELETE = TEAM + ".delete";

    static final String EMPLOYEE = "masterdata.employee";
    static final String EMPLOYEE_READ = EMPLOYEE + ".read";
    static final String EMPLOYEE_CREATE = EMPLOYEE + ".create";
    static final String EMPLOYEE_EDIT = EMPLOYEE + ".edit";
    static final String EMPLOYEE_DELETE = EMPLOYEE + ".delete";
    static final String EMPLOYEE_IMPORT = EMPLOYEE + ".import";

    static final String ROSTER = "masterdata.roster";
    static final String ROSTER_READ = ROSTER + ".read";
    static final String ROSTER_EDIT = ROSTER + ".edit";

    /** 生产日历（2026-11-24）：周模板、日期例外、停线时段 */
    static final String CALENDAR = "masterdata.calendar";
    static final String CALENDAR_READ = CALENDAR + ".read";
    static final String CALENDAR_EDIT = CALENDAR + ".edit";

    /** 停线原因：业务字典，客户可以自己加 */
    static final String DOWNTIME_REASON = "masterdata.downtimeReason";
    static final List<String> INITIAL_DOWNTIME_REASONS = List.of("MAINTENANCE", "STOCKTAKE", "TRAINING",
            "POWER_OUTAGE");

    /** 岗位：业务字典，客户自己维护 */
    static final String JOB_TITLE = "masterdata.jobTitle";
    static final List<String> INITIAL_JOB_TITLES = List.of("OPERATOR", "TEAM_LEADER", "TECHNICIAN", "INSPECTOR",
            "MAINTENANCE", "MATERIAL_HANDLER");

    @Bean
    PermissionGroup shiftPermissionGroup() {
        return new PermissionGroup(SHIFT, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup teamPermissionGroup() {
        return new PermissionGroup(TEAM,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }

    @Bean
    PermissionGroup employeePermissionGroup() {
        return new PermissionGroup(EMPLOYEE, List.of(PermissionGroup.READ, PermissionGroup.CREATE,
                PermissionGroup.EDIT, PermissionGroup.DELETE, PermissionGroup.IMPORT));
    }

    @Bean
    PermissionGroup rosterPermissionGroup() {
        return new PermissionGroup(ROSTER, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    PermissionGroup calendarPermissionGroup() {
        return new PermissionGroup(CALENDAR, List.of(PermissionGroup.READ, PermissionGroup.EDIT));
    }

    @Bean
    Dictionary downtimeReasonDictionary() {
        return Dictionary.business(DOWNTIME_REASON, INITIAL_DOWNTIME_REASONS);
    }

    @Bean
    Dictionary jobTitleDictionary() {
        return Dictionary.business(JOB_TITLE, INITIAL_JOB_TITLES);
    }
}
