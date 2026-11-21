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

    /** 只翻译一段文字（例如字段名称）。翻译键缺失时返回键本身。 */
    public String text(String key) {
        return messages.getMessage(key, null, key, LocaleContextHolder.getLocale());
    }

    /** 在 Spring MVC 之外（例如安全过滤器里）使用，需要自己传入语言。 */
    public ApiError error(Locale locale, String code, Object... args) {
        return new ApiError(code, messages.getMessage(code, plain(args), code, locale));
    }

    /**
     * 整数参数（主要是 ID）先转成普通文字，避免 MessageFormat 加千位分隔符，
     * 否则 "ID：117217837507936369" 会显示成 "ID：117,217,837,507,936,369"。
     */
    private static Object[] plain(Object[] args) {
        if (args == null) {
            return null;
        }
        Object[] result = args.clone();
        for (int i = 0; i < result.length; i++) {
            if (result[i] instanceof Long || result[i] instanceof Integer
                    || result[i] instanceof Short || result[i] instanceof java.math.BigInteger) {
                result[i] = result[i].toString();
            }
        }
        return result;
    }
}
