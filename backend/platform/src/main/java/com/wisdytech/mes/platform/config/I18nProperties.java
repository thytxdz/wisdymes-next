package com.wisdytech.mes.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Locale;

/**
 * 语言设置（第 7.8 节）。
 *
 * @param defaultLocale 工厂默认语言，用户没有单独设置时使用
 * @param supported     系统提供的语言
 */
@ConfigurationProperties("wisdymes.i18n")
public record I18nProperties(Locale defaultLocale, List<Locale> supported) {

    public I18nProperties {
        defaultLocale = defaultLocale == null ? Locale.SIMPLIFIED_CHINESE : defaultLocale;
        supported = supported == null || supported.isEmpty()
                ? List.of(Locale.SIMPLIFIED_CHINESE, Locale.US) : List.copyOf(supported);
    }

    public boolean isSupported(Locale locale) {
        return supported.contains(locale);
    }
}
