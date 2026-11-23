package com.wisdytech.mes.masterdata.process;

import com.wisdytech.mes.platform.PermissionGroup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 工艺标准和配方的权限（两组，分别授权：工艺标准一般给工艺 / 品质，配方一般给工艺 / 设备）。
 */
@Configuration(proxyBeanMethods = false)
class ProcessPermissions {

    static final String STANDARD = "masterdata.processStandard";
    static final String STANDARD_READ = STANDARD + ".read";
    static final String STANDARD_CREATE = STANDARD + ".create";
    static final String STANDARD_EDIT = STANDARD + ".edit";
    static final String STANDARD_DELETE = STANDARD + ".delete";

    static final String RECIPE = "masterdata.recipe";
    static final String RECIPE_READ = RECIPE + ".read";
    static final String RECIPE_CREATE = RECIPE + ".create";
    static final String RECIPE_EDIT = RECIPE + ".edit";
    static final String RECIPE_DELETE = RECIPE + ".delete";

    private static final List<String> ACTIONS = List.of(PermissionGroup.READ, PermissionGroup.CREATE,
            PermissionGroup.EDIT, PermissionGroup.DELETE);

    @Bean
    PermissionGroup processStandardPermissionGroup() {
        return new PermissionGroup(STANDARD, ACTIONS);
    }

    @Bean
    PermissionGroup recipePermissionGroup() {
        return new PermissionGroup(RECIPE, ACTIONS);
    }
}
