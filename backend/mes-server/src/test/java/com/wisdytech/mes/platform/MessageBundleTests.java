package com.wisdytech.mes.platform;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.io.support.EncodedResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多语言门禁：每个模块的中文、英文文案必须一一对应，漏翻一个键这个测试就失败。
 */
class MessageBundleTests {

    @Test
    void 每个模块的中英文文案键完全一致() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] chinese = resolver.getResources("classpath*:i18n/*/messages.properties");
        assertThat(chinese).hasSizeGreaterThanOrEqualTo(2);
        for (Resource zh : chinese) {
            Resource en = zh.createRelative("messages_en.properties");
            assertThat(en.exists()).as("缺少英文文案：" + en).isTrue();
            Properties zhKeys = PropertiesLoaderUtils.loadProperties(new EncodedResource(zh, "UTF-8"));
            Properties enKeys = PropertiesLoaderUtils.loadProperties(new EncodedResource(en, "UTF-8"));
            assertThat(enKeys.stringPropertyNames()).as(zh.toString())
                    .containsExactlyInAnyOrderElementsOf(zhKeys.stringPropertyNames());
        }
    }
}
