package com.wisdytech.mes.platform;

import java.util.List;

/**
 * 一组权限。每个模块把自己的权限声明成 Spring Bean，平台据此给管理员授权、生成角色配置界面。
 * <p>
 * 权限编码格式为 {@code 模块.对象.动作}，例如 {@code masterdata.material.read}。
 * 界面上的名称用翻译键 {@code permission.<权限编码>}。
 */
public record PermissionGroup(String code, List<String> actions) {

    public List<String> permissions() {
        return actions.stream().map(action -> code + "." + action).toList();
    }
}
