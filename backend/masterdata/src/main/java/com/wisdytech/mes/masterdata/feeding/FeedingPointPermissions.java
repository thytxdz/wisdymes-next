package com.wisdytech.mes.masterdata.feeding;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 上料点的权限：查看、新增（公共上料点）、编辑（公共上料点和型号模板）、删除。
 */
@Configuration(proxyBeanMethods = false)
class FeedingPointPermissions {

    static final String GROUP = "masterdata.feedingPoint";
    static final String READ = GROUP + ".read";
    static final String CREATE = GROUP + ".create";
    static final String EDIT = GROUP + ".edit";
    static final String DELETE = GROUP + ".delete";

    @Bean
    PermissionGroup feedingPointPermissionGroup() {
        return new PermissionGroup(GROUP,
                List.of(PermissionGroup.READ, PermissionGroup.CREATE, PermissionGroup.EDIT, PermissionGroup.DELETE));
    }
}
