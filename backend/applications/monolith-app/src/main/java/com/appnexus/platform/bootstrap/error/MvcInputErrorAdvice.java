package com.appnexus.platform.bootstrap.error;

import java.util.LinkedHashSet;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 统一 MVC 参数读取与校验失败，字段路径经过校验，原始提交值留在服务端边界之外。 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public final class MvcInputErrorAdvice {
    private static final String FIELD_PATH = "[a-zA-Z0-9_.\\[\\]-]{1,120}";

    /**
     * 处理受支持的 MVC 参数错误，保留 Spring 校验返回值失败的 500 语义。
     * @param failure MVC 读取、绑定或校验错误
     * @return 禁止缓存的统一错误体，表单校验可包含字段路径
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
        MissingServletRequestParameterException.class, HandlerMethodValidationException.class,
        MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> invalid(Exception failure) {
        if (failure instanceof HandlerMethodValidationException validation && validation.isForReturnValue()) {
            return AppExceptionAdvice.response(500, "HTTP_SYSTEM_FAILURE", Map.of(), null, true);
        }
        var response = AppExceptionAdvice.response(400, "HTTP_INVALID_REQUEST", Map.of(), null, false);
        var fields = new LinkedHashSet<String>();
        if (failure instanceof MethodArgumentNotValidException validation) {
            validation.getBindingResult().getFieldErrors().forEach(error -> fields.add(error.getField()));
        } else if (failure instanceof MissingServletRequestParameterException parameter) {
            fields.add(parameter.getParameterName());
        } else if (failure instanceof MethodArgumentTypeMismatchException mismatch) {
            fields.add(mismatch.getName());
        }
        var errors = fields.stream().filter(field -> field != null && field.matches(FIELD_PATH)).limit(20)
            .map(field -> Map.of("field", field, "code", "HTTP_INVALID_REQUEST")).toList();
        if (!errors.isEmpty()) response.getBody().setProperty("errors", errors);
        return response;
    }
}
