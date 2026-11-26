package com.wisdytech.mes.platform.config;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.OpenAPI;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 接口文档里的类型名（schema 名）必须唯一。
 * <p>
 * 接口文档默认只用类的简单名字。两个模块各自定义了同名的 record（比如都叫 {@code LineRef}），
 * 文档里只会留下其中一个的字段，前端生成的类型就错了，而且不会报错。
 * 这里在生成文档时检查：同一个名字对应了两个不同的类，文档生成就失败（门禁里的 {@code OpenApiSpecTests} 会报出来）。
 * <p>
 * 注意：springdoc 会吞掉解析类型时抛出的异常，所以解析时只记下冲突，等整份文档生成完再统一报错。
 * <p>
 * 解决办法：在其中的 record 上加 {@code @Schema(name = "带业务前缀的名字")}，例如 {@code RouteLineRef}。
 */
@Component
class UniqueSchemaNames implements ModelConverter, GlobalOpenApiCustomizer {

    private final Map<String, Class<?>> owners = new ConcurrentHashMap<>();
    private final Set<String> conflicts = ConcurrentHashMap.newKeySet();

    @Override
    public Schema resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        check(type);
        return chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
    }

    private void check(AnnotatedType type) {
        if (type.getType() == null) {
            return;
        }
        var javaType = Json.mapper().constructType(type.getType());
        Class<?> raw = javaType.getRawClass();
        // 只管本项目自己的、非泛型的对象类型；枚举在文档里是内联的，不占类型名
        if (!raw.getName().startsWith("com.wisdytech.") || raw.isEnum() || !javaType.getBindings().isEmpty()) {
            return;
        }
        String name = schemaName(raw);
        Class<?> previous = owners.putIfAbsent(name, raw);
        if (previous != null && previous != raw) {
            conflicts.add(name + "：" + previous.getName() + " / " + raw.getName());
        }
    }

    @Override
    public void customise(OpenAPI openApi) {
        if (!conflicts.isEmpty()) {
            throw new IllegalStateException("接口文档类型名重复，请在这些类上加 @Schema(name = \"带业务前缀的名字\")：\n"
                    + String.join("\n", new TreeSet<>(conflicts)));
        }
    }

    private static String schemaName(Class<?> raw) {
        var annotation = raw.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
        if (annotation != null && !annotation.name().isBlank()) {
            return annotation.name();
        }
        return raw.getSimpleName();
    }
}
