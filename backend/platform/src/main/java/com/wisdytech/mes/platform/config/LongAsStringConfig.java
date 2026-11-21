package com.wisdytech.mes.platform.config;

import io.swagger.v3.oas.models.media.StringSchema;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

/**
 * 接口里的 64 位整数（Java 的 {@code long} / {@code Long}）一律按<b>字符串</b>传。
 * <p>
 * 主键是 TSID（18～19 位数字），超过了 JavaScript 能精确表示的范围（2^53），按数字传到前端末几位会变。
 * 所以规则按类型定，不按字段名：所有 {@code long} 都是字符串，接口文档里也是 string，前端类型跟着变。
 * 计数、页码这类不会很大的数用 {@code int}，仍然按数字传。
 * 前端传上来的 ID 是字符串或数字都能接收。
 */
@Configuration(proxyBeanMethods = false)
class LongAsStringConfig {

    static {
        SpringDocUtils.getConfig()
                .replaceWithSchema(Long.class, new StringSchema().format("int64"))
                .replaceWithSchema(long.class, new StringSchema().format("int64"));
    }

    @Bean
    JacksonModule longAsStringModule() {
        return new SimpleModule("long-as-string")
                .addSerializer(Long.class, ToStringSerializer.instance)
                .addSerializer(Long.TYPE, ToStringSerializer.instance);
    }
}
