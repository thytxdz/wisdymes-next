package com.wisdytech.mes.platform;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 一个配置项。用下面的静态方法创建，例如 {@code ConfigItem.integer("platform.security.session.maxConcurrent", "session", 2, 1, 100)}。
 *
 * @param key          全局唯一的键，以组编码开头，例如 {@code platform.security.password.minLength}
 * @param section      在页面上属于哪一段（同一组里的小标题），例如 {@code password}
 * @param type         值的类型，界面按类型显示开关、数字框、文本框或下拉框
 * @param defaultValue 默认值：没改过时就是它
 * @param min          整数的最小值；文本的最短长度
 * @param max          整数的最大值；文本的最大长度
 * @param options      下拉选项（只有 {@link Type#OPTION} 有）
 */
public record ConfigItem(String key, String section, Type type, Object defaultValue, Integer min, Integer max,
                         List<String> options) {

    private static final Pattern KEY = Pattern.compile("^[a-z][a-zA-Z0-9]*(\\.[a-z][a-zA-Z0-9]*){2,5}$");

    public enum Type { BOOLEAN, INTEGER, TEXT, OPTION }

    public ConfigItem {
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("配置项的键不合法：" + key);
        }
        options = options == null ? List.of() : List.copyOf(options);
    }

    public static ConfigItem bool(String key, String section, boolean defaultValue) {
        return new ConfigItem(key, section, Type.BOOLEAN, defaultValue, null, null, null);
    }

    public static ConfigItem integer(String key, String section, int defaultValue, int min, int max) {
        return new ConfigItem(key, section, Type.INTEGER, defaultValue, min, max, null);
    }

    public static ConfigItem text(String key, String section, String defaultValue, int maxLength) {
        return new ConfigItem(key, section, Type.TEXT, defaultValue, 0, maxLength, null);
    }

    public static ConfigItem option(String key, String section, String defaultValue, List<String> options) {
        if (!options.contains(defaultValue)) {
            throw new IllegalArgumentException("默认值不在选项里：" + key);
        }
        return new ConfigItem(key, section, Type.OPTION, defaultValue, null, null, options);
    }
}
