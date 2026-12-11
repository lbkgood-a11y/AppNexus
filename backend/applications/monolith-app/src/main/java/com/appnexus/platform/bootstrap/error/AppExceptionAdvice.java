package com.appnexus.platform.bootstrap.error;

import com.appnexus.error.AppException;
import java.util.Map;
import com.appnexus.platform.RequestTraceFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 将统一抛出入口产生的结构化错误映射为组合应用的 HTTP 响应。 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class AppExceptionAdvice {
    private static final Logger log = LoggerFactory.getLogger(AppExceptionAdvice.class);

    /**
     * 仅处理已声明的应用错误，包括 MVC 能识别的包装异常。内部原因留在服务端。
     * @param failure 匹配到的结构化异常
     * @return 不可缓存的 ProblemDetail
     */
    @ExceptionHandler(AppException.class)
    public ResponseEntity<ProblemDetail> handle(AppException failure) {
        var definition = failure.definition();
        int status = switch (definition.kind()) {
            case INVALID_REQUEST -> 400;
            case AUTHENTICATION_REQUIRED -> 401;
            case ACCESS_DENIED -> 403;
            case RESOURCE_UNAVAILABLE -> 404;
            case CONFLICT -> 409;
            case BUSINESS_REJECTED -> 422;
            case RATE_LIMITED -> 429;
            case EXECUTION_CONTRACT, SYSTEM_FAILURE -> 500;
            case DEPENDENCY_UNAVAILABLE -> 503;
        };
        return response(status, definition.code(), failure.parameters(), failure.reason(), true);
    }

    static ResponseEntity<ProblemDetail> response(int status, String code, Map<String, Object> parameters, Enum<?> reason, boolean includeDetail) {
        var problem = ProblemDetail.forStatus(status);
        if (includeDetail) problem.setDetail(status >= 500 ? "服务暂时无法完成请求" : "请求无法完成");
        problem.setProperty("code", code);
        if (!parameters.isEmpty()) {
            problem.setProperty("params", parameters);
        }
        if (status >= 500) {
            String traceId = RequestTraceFilter.currentTraceId();
            problem.setProperty("traceId", traceId);
            // 只记录经过定义的标识，避免将底层异常原文或公开参数另行写入日志。
            log.error("应用请求失败 code={} status={} traceId={} reason={}", code,
                status, traceId, reason == null ? "none" : reason.name());
        }
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
