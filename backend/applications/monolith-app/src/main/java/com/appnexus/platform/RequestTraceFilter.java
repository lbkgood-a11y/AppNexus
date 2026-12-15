package com.appnexus.platform;

import com.appnexus.platform.audit.AuditRequestContext;
import com.appnexus.platform.audit.port.AuditRecords;
import io.opentelemetry.api.trace.Span;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/** 在组合应用的安全链之前发布请求关联标识并记录 HTTP 状态与处理耗时。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class RequestTraceFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestTraceFilter.class);
    private static final String TRACE_HEADER = "X-Trace-Id";
    private static final String MDC_KEY = "trace_id";
    private static final String TRACE_ATTRIBUTE = RequestTraceFilter.class.getName() + ".traceId";

    private final AuditRecords auditRecords;

    /** @param auditRecords 组合装配的固定审计持久化端口 */
    public RequestTraceFilter(AuditRecords auditRecords) { this.auditRecords = auditRecords; }

    /**
     * 返回当前请求的关联标识。独立 MVC 测试等无请求过滤器的调用仍可生成故障诊断编号。
     * @return 32 位小写十六进制标识
     */
    public static String currentTraceId() {
        String id = MDC.get(MDC_KEY);
        return id == null ? newTraceId() : id;
    }

    private static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** 让 Servlet 错误分派复用原请求标识。 */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    /**
     * 优先采用 Agent 已建立的 OpenTelemetry 上下文。未挂载 Agent 时保留日志与审计关联。
     * @param request Servlet 请求，用于跨分派保存同一标识
     * @param response Servlet 响应，在鉴权前设置追踪响应头
     * @param chain 原过滤链
     * @throws ServletException Servlet 处理失败
     * @throws IOException 请求或响应 I/O 失败
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var context = Span.current().getSpanContext();
        String traceId = (String) request.getAttribute(TRACE_ATTRIBUTE);
        if (traceId == null) {
            traceId = context.isValid() ? context.getTraceId() : newTraceId();
            request.setAttribute(TRACE_ATTRIBUTE, traceId);
        }
        response.setHeader(TRACE_HEADER, traceId);
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, traceId);
        long start = System.nanoTime();
        boolean failed = true;
        try (var audit = AuditRequestContext.open(traceId)) {
            try {
                chain.doFilter(request, response);
                failed = false;
            } finally {
                long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                int status = failed && !response.isCommitted() ? 500 : response.getStatus();
                writeCompletion(audit, elapsed, status);
                // 只记录路由模板，避免路径参数、查询参数和凭据进入访问日志。
                Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                LOG.info("HTTP method={} route={} status={} elapsed_ms={}", request.getMethod(),
                    route == null ? "-" : route, status, elapsed);
            }
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
    private void writeCompletion(AuditRequestContext audit, long elapsedMs, int status) {
        try {
            if (audit.hasRecorded()) auditRecords.complete(audit.getRequestKey(), elapsedMs, status);
        } catch (RuntimeException unavailable) {
            // 回填失败不影响业务结果，并独立尝试留存失败摘要。
            LOG.warn("审计响应耗时回填失败 traceId={}", audit.getTraceId());
        }
        var failure = audit.failure(status, elapsedMs);
        if (failure != null) {
            try {
                auditRecords.appendFailure(failure);
            } catch (RuntimeException unavailable) {
                // 独立写入时业务事务已结束。审计存储不可用时保留原 HTTP 结果并告警。
                LOG.error("关键操作失败审计未持久化 traceId={} operation={} outcome={} status={}",
                    failure.traceId(), failure.attempt().operation(), failure.outcome(), failure.status());
            }
            return;
        }
        var writeOutcome = audit.writeOutcome(status, elapsedMs);
        if (writeOutcome == null) return;
        try {
            auditRecords.appendWriteOperation(writeOutcome);
        } catch (RuntimeException unavailable) {
            // 统一写操作审计独立于原业务事务；存储异常只告警，不破坏已完成的业务响应。
            LOG.error("统一写操作审计未持久化 traceId={} operation={} outcome={} status={}",
                writeOutcome.traceId(), writeOutcome.operation().operationId(), writeOutcome.outcome(),
                writeOutcome.status());
        }
    }
}
