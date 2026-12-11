package com.appnexus.error;

import java.util.Objects;

/**
 * 已发布跨模块拒绝协议的兼容基类。保留领域异常类型、公开码及协议状态，
 * 供统一响应出口使用。新用例的规范错误仍通过 AppException 建立。
 */
public abstract class ProtocolRejection extends RuntimeException {
    private final String code;
    private final int status;

    /**
     * 建立已发布的协议拒绝。
     * @param code 所属领域维护的公开错误码
     * @param status 已发布的错误响应状态，范围 400–599
     */
    protected ProtocolRejection(String code, int status) {
        super(Objects.requireNonNull(code));
        if (status < 400 || status > 599) {
            throw new IllegalArgumentException("协议拒绝状态须在 400–599 内");
        }
        this.code = code;
        this.status = status;
    }

    /** @return 已发布的公开错误码 */
    public final String code() { return code; }

    /** @return 已发布的错误响应状态 */
    public final int status() { return status; }
}
