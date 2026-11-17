package com.wisdytech.mes.platform;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 一组系统配置（2026-11-16 决策：配置项由代码声明，客户只能改值，不能在界面上新增或删除）。
 * 每个模块把自己的配置声明成 Spring Bean，"系统配置"页面按组显示，数据库里只保存改过的值。
 * <p>
 * 界面上的名称用翻译键，写在声明这组配置的模块的 messages 文件里：
 * <ul>
 *   <li>组：{@code config.group.<组编码>}；分段：{@code config.section.<组编码>.<分段>}</li>
 *   <li>配置项：{@code config.item.<键>}；说明：{@code config.hint.<键>}</li>
 *   <li>下拉选项：{@code config.option.<键>.<选项>}</li>
 * </ul>
 * 漏写名称时 {@code ConfigApiTests} 会失败。
 *
 * @param code       组编码，格式 {@code 模块.组}，例如 {@code platform.security}
 * @param permission 这组配置对应的权限对象，查看需要 {@code <permission>.read}，修改需要 {@code <permission>.edit}。
 *                   声明配置的模块要同时声明这个 {@link PermissionGroup}
 * @param standalone 为真时不在通用的"系统配置"页面里显示，而是有自己的页面（例如"登录与安全设置"）
 * @param items      配置项，按界面上的显示顺序排列
 * @param validator  多个配置项之间的规则（例如"提醒天数不能大于有效期"），没有就传 {@link #NO_RULES}
 */
public record ConfigGroup(String code, String permission, boolean standalone, List<ConfigItem> items,
                          Validator validator) {

    /** 没有跨配置项的规则。 */
    public static final Validator NO_RULES = values -> {
    };

    private static final Pattern CODE = Pattern.compile("^[a-z][a-z0-9]*\\.[a-z][a-zA-Z0-9]*$");

    public ConfigGroup {
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("配置组编码必须是 模块.组 格式：" + code);
        }
        for (ConfigItem item : items) {
            if (!item.key().startsWith(code + ".")) {
                throw new IllegalArgumentException("配置项的键必须以组编码开头：" + item.key());
            }
        }
        items = List.copyOf(items);
    }

    public String module() {
        return code.substring(0, code.indexOf('.'));
    }

    /**
     * 保存前检查多个配置项之间的规则。{@code values} 是保存后每个配置项的值（没改的用当前值或默认值），
     * 不符合时抛出 {@link BusinessException}。
     */
    @FunctionalInterface
    public interface Validator {
        void validate(Map<String, Object> values);
    }
}
