package com.appnexus.error;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 应用错误的统一抛出入口。业务模块持有自身定义，协议边界负责响应和翻译。 */
public final class AppException extends RuntimeException {
    /** 失败语义，供协议边界选择响应状态。 */
    public enum Kind {
        INVALID_REQUEST, AUTHENTICATION_REQUIRED, ACCESS_DENIED, RESOURCE_UNAVAILABLE, RATE_LIMITED,
        BUSINESS_REJECTED, CONFLICT, EXECUTION_CONTRACT, DEPENDENCY_UNAVAILABLE, SYSTEM_FAILURE
    }

    /**
     * 一个公开码的稳定声明。参数以精确类型校验，调用方只提供可公开值。
     * @param code 所属能力维护的大写蛇形错误码
     * @param kind 失败子类
     * @param parameters 必需参数名及类型，仅支持整数、布尔值和枚举标识；无参数传空 Map
     */
    public record Definition(String code, Kind kind, Map<String, Class<?>> parameters) {
        public Definition {
            if (!Objects.requireNonNull(code).matches("[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+")) {
                throw new IllegalArgumentException("错误码必须使用大写蛇形命名");
            }
            Objects.requireNonNull(kind);
            parameters = Map.copyOf(parameters);
            for (Class<?> type : parameters.values()) {
                if (type != Integer.class && type != Long.class && type != Boolean.class && !type.isEnum()) {
                    throw new IllegalArgumentException("公开参数类型不受支持");
                }
            }
        }
    }

    private final Definition definition;
    private final Map<String, Object> parameters;
    private final Enum<?> reason;

    private AppException(Definition definition, Map<String, ?> parameters, Enum<?> reason, Throwable cause) {
        super(definition.code(), cause);
        this.definition = definition;
        this.reason = reason;
        if (!definition.parameters().keySet().equals(parameters.keySet())) {
            throw new IllegalArgumentException("公开参数与错误定义不一致");
        }
        var safe = new LinkedHashMap<String, Object>();
        definition.parameters().forEach((key, type) -> {
            Object value = parameters.get(key);
            if (!type.isInstance(value)) throw new IllegalArgumentException("公开参数类型与错误定义不一致");
            safe.put(key, value instanceof Enum<?> identifier ? identifier.name() : value);
        });
        this.parameters = Map.copyOf(safe);
    }

    /**
     * 建立可用 Java throw 直接抛出的业务或应用错误。
     * @param definition 所属模块的稳定错误定义
     * @param parameters 精确匹配定义的公开参数；无参数传空 Map
     * @return 携带结构化错误的非受检异常
     * @throws IllegalArgumentException 参数不符合定义
     */
    public static AppException of(Definition definition, Map<String, ?> parameters) {
        if (definition.kind() == Kind.EXECUTION_CONTRACT) {
            throw new IllegalArgumentException("执行契约错误必须通过 contract 提供内部原因");
        }
        return new AppException(definition, parameters, null, null);
    }

    /**
     * 建立执行契约异常，内部原因仅供运维诊断。
     * @param definition 子类必须为 EXECUTION_CONTRACT，且无公开参数
     * @param reason 所属组件声明的固定内部原因
     * @param cause 可空的原始异常，禁止直接序列化或写入公开日志字段
     * @return 携带诊断信息的非受检异常
     * @throws IllegalArgumentException 定义类别或参数不符合要求
     */
    public static AppException contract(Definition definition, Enum<?> reason, Throwable cause) {
        if (definition.kind() != Kind.EXECUTION_CONTRACT) {
            throw new IllegalArgumentException("定义必须是执行契约错误");
        }
        return new AppException(definition, Map.of(), Objects.requireNonNull(reason), cause);
    }

    /** @return 稳定错误定义 */
    public Definition definition() { return definition; }

    /** @return 通过定义校验的不可变公开参数 */
    public Map<String, Object> parameters() { return parameters; }

    /** @return 固定内部原因，仅执行契约错误提供 */
    public Enum<?> reason() { return reason; }
}
