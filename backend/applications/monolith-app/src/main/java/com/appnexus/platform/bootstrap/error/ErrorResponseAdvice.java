package com.appnexus.platform.bootstrap.error;

import com.appnexus.platform.configuration.ErrorMessageManagement;
import com.appnexus.platform.audit.AuditRequestContext;
import java.util.Map;
import java.util.Set;
import com.appnexus.platform.RequestTraceFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** 在组合应用统一收束已有 MVC 错误体，保留端点已决定的状态、公开码和协议头。 */
@ControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public final class ErrorResponseAdvice implements ResponseBodyAdvice<Object> {
    private static final Logger LOG = LoggerFactory.getLogger(ErrorResponseAdvice.class);
    private static final Set<String> LEGACY_FIELDS = Set.of("status", "code", "field");

    private final ErrorMessageManagement messages;

    /** 测试与无文案存储环境使用客户端默认翻译。 */
    public ErrorResponseAdvice() { this(null); }

    /** @param messages 发布文案查询；查询失败保持原错误响应 */
    @org.springframework.beans.factory.annotation.Autowired
    public ErrorResponseAdvice(ErrorMessageManagement messages) { this.messages = messages; }

    /** @return 允许 MVC 回调按已选媒体类型、实际状态和正文结构判断 */
    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    /**
     * 仅处理 ProblemDetail 或固定形状的失败 Map；正常业务体及其他协议保持原样。
     * @param body MVC 即将写入的正文
     * @param method MVC 响应方法签名
     * @param contentType 已选媒体类型
     * @param converter 已选响应转换器
     * @param request 当前请求
     * @param response 尚未写入的响应
     * @return 原正文或规范化的错误体
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(response instanceof ServletServerHttpResponse servlet)) return body;
        int status = servlet.getServletResponse().getStatus();
        if (status < 400 || status > 599) return body;

        if (method.getContainingClass() == ApplicationErrorController.class && body instanceof Map<?, ?> fallback
                && ApplicationErrorController.defaultCode(status).equals(fallback.get("code"))) {
            var active = published(ApplicationErrorController.defaultCode(status), status);
            if (active == null) return body;
            var enriched = new java.util.LinkedHashMap<Object, Object>(fallback);
            enriched.put("messages", active);
            return enriched;
        }

        ProblemDetail problem;
        if (body instanceof ProblemDetail supplied) {
            problem = supplied;
        } else if (body instanceof Map<?, ?> legacy && code(legacy.get("code")) != null
                && legacy.get("status") instanceof Number number && number.intValue() == status
                && LEGACY_FIELDS.containsAll(legacy.keySet())
                && (MediaType.APPLICATION_JSON.isCompatibleWith(contentType)
                    || MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(contentType))) {
            problem = ProblemDetail.forStatus(status);
            problem.setProperty("code", legacy.get("code"));
            if (legacy.get("field") instanceof String field && field.matches("[a-zA-Z0-9_.\\[\\]-]{1,120}")) {
                problem.setProperty("field", field);
            }
        } else {
            return body;
        }

        Object candidate = problem.getProperties() == null ? null : problem.getProperties().get("code");
        String errorCode = code(candidate);
        if (errorCode == null) {
            errorCode = ApplicationErrorController.defaultCode(status);
            problem.setProperty("code", errorCode);
            // 框架自动生成的说明可包含资源路径或解析异常原文。
            problem.setDetail(null);
            problem.setInstance(null);
        }
        if (status >= 500 && problem.getProperties().get("traceId") == null) {
            String traceId = RequestTraceFilter.currentTraceId();
            problem.setProperty("traceId", traceId);
            LOG.error("MVC 请求失败 status={} code={} traceId={}", status, errorCode, traceId);
        }
        var audit = AuditRequestContext.current();
        if (audit != null) audit.reason(errorCode);
        var active = published(errorCode, status);
        if (active != null) problem.setProperty("messages", active);
        response.getHeaders().setCacheControl(CacheControl.noStore());
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return problem;
    }

    private ErrorMessageManagement.Templates published(String code, int status) {
        if (messages == null) return null;
        try {
            return messages.published(code, status);
        } catch (RuntimeException unavailable) {
            // 查询失败时保留原响应，也不记录异常原文或用户响应内容。
            LOG.debug("发布文案暂不可用 code={}", code);
            return null;
        }
    }
    private static String code(Object value) {
        return value instanceof String text && text.matches("[A-Z][A-Z0-9_]{1,95}") ? text : null;
    }
}
