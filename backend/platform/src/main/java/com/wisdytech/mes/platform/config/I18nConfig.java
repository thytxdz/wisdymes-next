package com.wisdytech.mes.platform.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.io.IOException;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 后端多语言（第 7.8 节）。
 * <p>
 * 每个模块把文案放在 {@code i18n/<模块名>/messages.properties}（中文）和 {@code messages_en.properties}（英文），
 * 这里自动找到所有模块的文案，不需要逐个登记。按产品版本少装一个模块，它的文案也就跟着不在了。
 * <p>
 * 语言取自请求头 Accept-Language：前端按用户的语言设置发送。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(I18nProperties.class)
class I18nConfig {

    @Bean
    MessageSource messageSource() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:i18n/*/messages.properties");
        TreeSet<String> basenames = new TreeSet<>();
        for (Resource file : files) {
            String path = Objects.requireNonNull(file.getURL()).toString();
            String module = path.replaceAll(".*/i18n/([^/]+)/messages\\.properties$", "$1");
            basenames.add("i18n/" + module + "/messages");
        }
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasenames(basenames.toArray(String[]::new));
        source.setDefaultEncoding("UTF-8");
        // 找不到对应语言时用中文文案，而不是跟着服务器操作系统的语言走
        source.setFallbackToSystemLocale(false);
        return source;
    }

    @Bean
    LocaleResolver localeResolver(I18nProperties properties) {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setSupportedLocales(properties.supported());
        resolver.setDefaultLocale(properties.defaultLocale());
        return resolver;
    }
}
