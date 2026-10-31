package com.wisdytech.mes.platform.web;

import com.wisdytech.mes.platform.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

/**
 * 把各种异常统一转换成 {@link ApiError}。业务代码只需要抛 {@link BusinessException}，不要自己拼错误返回。
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ErrorMessages messages;

    GlobalExceptionHandler(ErrorMessages messages) {
        this.messages = messages;
    }

    @ExceptionHandler
    ResponseEntity<ApiError> business(BusinessException e) {
        return ResponseEntity.status(e.getStatus()).body(messages.error(e.getCode(), e.getArgs()));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> invalid(MethodArgumentNotValidException e) {
        List<ApiError.FieldError> fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ApiError.FieldError(f.getField(), f.getDefaultMessage()))
                .toList();
        ApiError base = messages.error("platform.request.invalid");
        return ResponseEntity.badRequest().body(new ApiError(base.code(), base.message(), fields));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> invalidParameter(HandlerMethodValidationException e) {
        return ResponseEntity.badRequest().body(messages.error("platform.request.invalid"));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestPartException.class})
    ResponseEntity<ApiError> unreadable(Exception e) {
        return ResponseEntity.badRequest().body(messages.error("platform.request.unreadable"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> tooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.badRequest().body(messages.error("platform.file.tooLarge"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> denied(AuthorizationDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(messages.error("platform.auth.forbidden"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> notFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(messages.error("platform.request.notFound"));
    }

    @ExceptionHandler
    ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("未处理的异常", e);
        return ResponseEntity.internalServerError().body(messages.error("platform.internal"));
    }
}
