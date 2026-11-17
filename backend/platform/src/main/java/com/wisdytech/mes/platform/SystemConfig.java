package com.wisdytech.mes.platform;

/**
 * 读取系统配置的当前值（客户改过就是改过的值，没改过就是代码里声明的默认值）。
 * <p>
 * 每次调用都读数据库（按主键查一行，很快），不在内存里缓存：多个实例同时运行时，改了马上全部生效。
 * 键必须是某个 {@link ConfigGroup} 里声明过的，否则抛出 {@link IllegalArgumentException}。
 */
public interface SystemConfig {

    boolean bool(String key);

    int integer(String key);

    /** 文本和下拉选项都用它读。 */
    String text(String key);
}
