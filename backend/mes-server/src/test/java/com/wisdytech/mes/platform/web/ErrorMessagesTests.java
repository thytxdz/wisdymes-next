package com.wisdytech.mes.platform.web;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误说明里的 ID 不能带千位分隔符（MessageFormat 默认会把数字格式化成 117,217,…）。
 */
class ErrorMessagesTests {

    private final ErrorMessages messages = new ErrorMessages(source());

    private static ReloadableResourceBundleMessageSource source() {
        ReloadableResourceBundleMessageSource source = new ReloadableResourceBundleMessageSource();
        source.setBasename("classpath:i18n/masterdata/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }

    @Test
    void 不存在提示里的ID没有千位分隔符() {
        long id = 117217837507936369L;
        String zh = messages.error(Locale.SIMPLIFIED_CHINESE, "masterdata.material.notFound", id).message();
        String en = messages.error(Locale.ENGLISH, "masterdata.material.notFound", id).message();
        assertThat(zh).contains("117217837507936369").doesNotContain(",");
        assertThat(en).contains("117217837507936369").doesNotContain("117,");
    }
}
