package com.wisdytech.mes.platform;

/**
 * 查询工厂信息。其他模块要用工厂时区、默认语言时，注入这个接口。
 * <p>
 * 每次调用都读数据库（只有一行，很快），不在内存里缓存：多个实例同时运行时，改了马上全部生效。
 */
public interface SiteProfile {

    SiteInfo current();
}
