package com.wisdytech.mes.platform.web;

import java.util.List;

/**
 * 所有接口出错时的统一返回格式。{@code code} 给程序判断用，{@code message} 是按用户语言翻译好的说明。
 */
public record ApiError(String code, String message, List<FieldError> fieldErrors) {

    public ApiError(String code, String message) {
        this(code, message, List.of());
    }

    /** 表单某个字段的错误，前端显示在对应输入框下面。 */
    public record FieldError(String field, String message) {
    }
}
