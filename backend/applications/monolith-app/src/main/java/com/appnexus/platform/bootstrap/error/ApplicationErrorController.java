package com.appnexus.platform.bootstrap.error;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import com.appnexus.platform.RequestTraceFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

/** 将组合应用未处理的 Servlet 错误分派转换为安全的公共响应。 */
@Controller
public final class ApplicationErrorController extends BasicErrorController {
    private static final Logger log = LoggerFactory.getLogger(ApplicationErrorController.class);

    /**
     * 复用 Spring Boot 注册的错误路径及浏览器 HTML 错误处理。
     * @param attributes 框架提供的错误属性，供继承的 HTML 处理使用
     * @param properties Spring Boot 的 Web 错误处理配置
     */
    public ApplicationErrorController(ErrorAttributes attributes, WebProperties properties) {
        super(attributes, properties.getError());
    }

    /**
     * 保留容器判定的错误状态，禁止直接访问错误路径时读取任何错误上下文。
     * @param request Servlet 容器请求，错误上下文仅读取容器分派属性
     * @return 禁止缓存的 ProblemDetail；系统错误包含服务端生成的日志关联编号
     */
    @Override
    public ResponseEntity<Map<String, Object>> error(HttpServletRequest request) {
        int status = 404;
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            Object dispatchedStatus = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
            status = dispatchedStatus instanceof Integer value && value >= 400 && value <= 599 ? value : 500;
        }

        String code = defaultCode(status);
        var problem = new LinkedHashMap<String, Object>();
        problem.put("type", "about:blank");
        problem.put("status", status);
        problem.put("detail", status >= 500 ? "服务暂时无法完成请求" : "请求无法完成");
        problem.put("code", code);
        if (status >= 500) {
            String traceId = RequestTraceFilter.currentTraceId();
            problem.put("traceId", traceId);
            Object exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
            // 禁止将异常消息、请求路径或任意正文写入诊断事件。
            Throwable cause = exception instanceof Throwable failure ? NestedExceptionUtils.getMostSpecificCause(failure) : null;
            String exceptionType = cause == null ? "none" : cause.getClass().getName();
            log.error("Servlet 请求失败 code={} status={} traceId={} exceptionType={}", code, status, traceId, exceptionType);
        }
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    /** @param status HTTP 失败状态 @return 应用公共兜底码 */
    static String defaultCode(int status) {
        return switch (status) {
            case 400 -> "HTTP_INVALID_REQUEST";
            case 401 -> "HTTP_AUTHENTICATION_REQUIRED";
            case 403 -> "HTTP_ACCESS_DENIED";
            case 404 -> "HTTP_RESOURCE_UNAVAILABLE";
            case 429 -> "HTTP_RATE_LIMITED";
            case 503 -> "HTTP_SERVICE_UNAVAILABLE";
            default -> status >= 500 ? "HTTP_SYSTEM_FAILURE" : "HTTP_REQUEST_REJECTED";
        };
    }
}
