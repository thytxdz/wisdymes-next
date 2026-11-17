package com.wisdytech.mes.platform;

import java.util.regex.Pattern;

/**
 * 一条编码规则（2026-11-16 决策：规则由代码声明，客户只能改格式、不能新增或删除）。
 * 需要自动编号的业务对象（工单、检验单、电芯码……）在自己的模块里把规则声明成 Spring Bean，
 * 用 {@link CodeGenerator#next(String)} 取号。
 * <p>
 * 权限按模块：查看 {@code <模块>.codeRule.read}、修改 {@code <模块>.codeRule.edit}，声明规则的模块要同时声明这个
 * {@link PermissionGroup}。界面名称的翻译键：{@code codeRule.name.<编码>}、{@code codeRule.hint.<编码>}。
 *
 * @param code          编码，格式 {@code 模块.名称}，例如 {@code qm.inspectionNo}
 * @param defaultFormat 代码里的默认格式，客户没改过时用它
 */
public record CodeRule(String code, CodeFormat defaultFormat) {

    private static final Pattern CODE = Pattern.compile("^[a-z][a-z0-9]*\\.[a-z][a-zA-Z0-9]*$");

    public CodeRule {
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("编码规则的编码必须是 模块.名称 格式：" + code);
        }
        defaultFormat.validate();
    }

    public String module() {
        return code.substring(0, code.indexOf('.'));
    }

    public String readPermission() {
        return module() + ".codeRule.read";
    }

    public String editPermission() {
        return module() + ".codeRule.edit";
    }
}
