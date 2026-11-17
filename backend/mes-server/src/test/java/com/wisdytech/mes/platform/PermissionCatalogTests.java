package com.wisdytech.mes.platform;

import com.wisdytech.mes.IntegrationTest;
import com.wisdytech.mes.platform.security.PermissionCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 权限名称门禁：每个模块声明的权限（模块、对象、特殊动作）都必须有中英文名称，
 * 否则角色配置界面上会显示成翻译键。
 */
@IntegrationTest
class PermissionCatalogTests {

    @Autowired
    PermissionCatalog catalog;

    @Autowired
    MessageSource messages;

    @Test
    void 每个权限都有中英文名称() {
        assertThat(catalog.labelKeys()).isNotEmpty();
        for (String key : catalog.labelKeys()) {
            for (Locale locale : new Locale[] {Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH}) {
                String label = messages.getMessage(key, null, null, locale);
                assertThat(label).as("缺少权限名称 " + key + "（" + locale + "）").isNotBlank();
            }
        }
    }

    @Test
    void 标准动作的名称由平台统一提供_物料有全部六个标准动作() {
        PermissionCatalog.GroupNode material = catalog.tree(Locale.SIMPLIFIED_CHINESE).stream()
                .flatMap(m -> m.groups().stream())
                .filter(g -> g.code().equals("masterdata.material"))
                .findFirst().orElseThrow();
        assertThat(material.label()).isEqualTo("物料");
        assertThat(material.actions()).extracting(PermissionCatalog.ActionNode::label)
                .containsExactly("查看", "新增", "编辑", "删除", "导出", "导入");
    }

    @Test
    void 系统管理排在最后() {
        var modules = catalog.tree(Locale.ENGLISH);
        assertThat(modules.getLast().code()).isEqualTo("platform");
        assertThat(modules.getLast().label()).isEqualTo("System");
    }
}
