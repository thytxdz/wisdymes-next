package com.wisdytech.mes.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Locale;

/**
 * 语言设置（第 7.8 节）。
 *
 * @param defaultLocale 还不知道是谁时（例如登录失败的提示）使用的语言。登录后用户没有自己选语言时，
 *                      用工厂信息里的默认语言（{@code platform.site}），不用这个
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
