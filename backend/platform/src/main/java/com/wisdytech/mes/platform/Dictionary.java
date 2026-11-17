package com.wisdytech.mes.platform;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 一个字典（2026-11-16 决策）。每个模块把自己的字典声明成 Spring Bean，"字典配置"页面按模块显示。
 * <ul>
 *   <li>{@link Kind#SYSTEM 系统字典}：状态、类型这类驱动程序逻辑的值，由代码声明（{@link #values()}）。
 *   客户不能增删值、不能改编码，只能改显示名称（各语言），可以恢复默认；</li>
 *   <li>{@link Kind#BUSINESS 业务字典}：停机原因、故障原因这类只用来选择、不影响程序逻辑的列表，
 *   值由客户维护，有数据状态（草稿、启用、停用）。</li>
 * </ul>
 * 带额外属性的列表（缺陷代码要有严重程度、计量单位要有换算关系）不是字典，要做成主数据。
 * <p>
 * 权限按模块：查看 {@code <模块>.dict.read}、修改 {@code <模块>.dict.edit}，声明字典的模块要同时声明这个
 * {@link PermissionGroup}。界面名称的翻译键：字典 {@code dict.name.<编码>}、说明 {@code dict.hint.<编码>}、
 * 系统字典值的默认名称 {@code dict.value.<编码>.<值>}。漏写时 {@code DictionaryApiTests} 会失败。
 *
 * @param code   编码，格式 {@code 模块.名称}，例如 {@code eq.stopReason}
 * @param values 系统字典的值（按显示顺序）；业务字典传空列表
 */
public record Dictionary(String code, Kind kind, List<String> values) {

    public enum Kind { SYSTEM, BUSINESS }

    private static final Pattern CODE = Pattern.compile("^[a-z][a-z0-9]*\\.[a-z][a-zA-Z0-9]*$");

    public Dictionary {
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("字典编码必须是 模块.名称 格式：" + code);
        }
        if ((kind == Kind.SYSTEM) == values.isEmpty()) {
            throw new IllegalArgumentException("系统字典必须声明值，业务字典不能声明值：" + code);
        }
        values = List.copyOf(values);
    }

    public static Dictionary system(String code, List<String> values) {
        return new Dictionary(code, Kind.SYSTEM, values);
    }

    public static Dictionary business(String code) {
        return new Dictionary(code, Kind.BUSINESS, List.of());
    }

    public String module() {
        return code.substring(0, code.indexOf('.'));
    }

    /** 查看这个字典需要的权限。 */
    public String readPermission() {
        return module() + ".dict.read";
    }

    public String editPermission() {
        return module() + ".dict.edit";
    }
}
