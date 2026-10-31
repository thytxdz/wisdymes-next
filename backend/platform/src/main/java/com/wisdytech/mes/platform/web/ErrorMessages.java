package com.wisdytech.mes.platform.web;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 把错误码翻译成当前用户语言的说明。翻译键缺失时直接显示错误码，方便发现漏翻。
 */
@Component
public class ErrorMessages {

    private final MessageSource messages;

    ErrorMessages(MessageSource messages) {
        this.messages = messages;
    }

    public ApiError error(String code, Object... args) {
        return error(LocaleContextHolder.getLocale(), code, args);
    }

    /** 在 Spring MVC 之外（例如安全过滤器里）使用，需要自己传入语言。 */
    public ApiError error(Locale locale, String code, Object... args) {
        return new ApiError(code, messages.getMessage(code, args, code, locale));
    }
}
