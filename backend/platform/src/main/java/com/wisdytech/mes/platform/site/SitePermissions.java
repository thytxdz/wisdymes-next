package com.wisdytech.mes.platform.site;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 工厂信息的权限。读取不需要单独授权：所有登录用户都要用到工厂时区，界面上也要显示工厂名称。
 */
@Configuration(proxyBeanMethods = false)
class SitePermissions {

    static final String GROUP = "platform.site";
    static final String EDIT = GROUP + ".edit";

    @Bean
    PermissionGroup sitePermissionGroup() {
        return new PermissionGroup(GROUP, List.of(PermissionGroup.EDIT));
    }
}
