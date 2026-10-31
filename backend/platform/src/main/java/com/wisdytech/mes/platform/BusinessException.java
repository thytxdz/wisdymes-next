package com.wisdytech.mes.platform;

import org.springframework.http.HttpStatus;

/**
 * 业务错误。{@code code} 同时是翻译键：在模块的 {@code i18n/<模块>/messages*.properties} 里给出中英文说明，
 * 接口返回时按用户的语言翻译，{@code args} 依次填进说明里的 {0}、{1}。
 */
public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient Object[] args;

    public BusinessException(String code, Object... args) {
        this(HttpStatus.BAD_REQUEST, code, args);
    }

    public BusinessException(HttpStatus status, String code, Object... args) {
        super(code);
        this.status = status;
        this.code = code;
        this.args = args;
    }

    /** 要找的数据不存在（404）。 */
    public static BusinessException notFound(String code, Object... args) {
        return new BusinessException(HttpStatus.NOT_FOUND, code, args);
    }

    /** 与现有数据冲突（409），例如编码重复、别人已经先改过。 */
    public static BusinessException conflict(String code, Object... args) {
        return new BusinessException(HttpStatus.CONFLICT, code, args);
    }

    /** 数据已被别人修改（乐观锁版本号对不上）。所有模块共用这个错误。 */
    public static BusinessException staleVersion() {
        return conflict("platform.data.staleVersion");
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public Object[] getArgs() {
        return args;
    }
}
