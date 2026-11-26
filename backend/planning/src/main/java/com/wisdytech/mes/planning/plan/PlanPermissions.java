package com.wisdytech.mes.planning.plan;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
class PlanPermissions {

    static final String PLAN = "planning.plan";
    static final String READ = PLAN + ".read";
    static final String CREATE = PLAN + ".create";
    static final String EDIT = PLAN + ".edit";
    static final String DELETE = PLAN + ".delete";

    @Bean
    PermissionGroup productionPlanPermissions() {
        return new PermissionGroup(PLAN, List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT,
                PermissionGroup.DELETE));
    }
}
