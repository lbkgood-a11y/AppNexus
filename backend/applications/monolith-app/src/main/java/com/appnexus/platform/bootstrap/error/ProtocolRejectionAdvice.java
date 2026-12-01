package com.appnexus.platform.bootstrap.error;

import com.appnexus.contracts.data.DataContract;
import com.appnexus.error.ProtocolRejection;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 在专用 MVC 语义之后统一处理已发布的跨模块拒绝。 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public final class ProtocolRejectionAdvice {
    /**
     * 保持已有公开码及状态，不改变入口已定义的授权防泄漏映射。
     * @param failure 领域公开契约的拒绝
     * @return 禁止缓存的统一错误体
     */
    @ExceptionHandler(ProtocolRejection.class)
    public ResponseEntity<ProblemDetail> handle(ProtocolRejection failure) {
        return AppExceptionAdvice.response(failure.status(), failure.code(), Map.of(), null, false);
    }

    /**
     * 将数据契约的单字段校验归一到既有 field 扩展。
     * @param failure 仅携带字段路径及稳定码的校验拒绝
     * @return HTTP 400 的统一错误体
     */
    @ExceptionHandler(DataContract.Violation.class)
    public ResponseEntity<ProblemDetail> handleFieldViolation(DataContract.Violation failure) {
        var problem = ProblemDetail.forStatus(400);
        problem.setProperty("code", failure.getMessage());
        problem.setProperty("field", failure.path());
        return ResponseEntity.badRequest().cacheControl(org.springframework.http.CacheControl.noStore())
            .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
