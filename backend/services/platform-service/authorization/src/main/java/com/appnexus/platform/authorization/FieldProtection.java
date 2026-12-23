package com.appnexus.platform.authorization;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 集中字段策略判定与投影端口；原文只在服务端，业务用例不实现自己的遮盖算法。 */
public interface FieldProtection {
    /**
     * 带字段限制元数据的结构化投影结果，支持数值型敏感列脱敏（值置空并通过 maskedFields 标记，不破坏数值 JSON 契约）。
     * @param values 投影后的字段值映射（HIDDEN 字段已移除，数值型 MASKED 字段置为 null）
     * @param restrictions 当前主体在该资源上的生效字段限制
     * @param maskedFields 本次投影中被脱敏遮盖的字段集合（含文本与数值型字段）
     */
    record ProjectedRecord(Map<String, Object> values, Map<String, FieldSecurity.Mode> restrictions, Set<String> maskedFields) {}

    /**
     * 查询主体的强制字段限制，多个有效角色取最严格模式。
     * @param subject 可信主体；上下文无效时不得回退原文
     * @param resource 目录中的稳定资源名
     * @return 字段到展示模式的只读映射，不含原值
     */
    Map<String,FieldSecurity.Mode> restrictions(AccessAuthorization.Subject subject,String resource);
    /**
     * 投影已授权记录的契约字段，仅输出资源声明字段；不授予行或功能权限。
     * @param subject 当前可信主体，不得跨请求缓存
     * @param resource 同一对象声明的资源编码
     * @param values 服务端原值，禁止记录日志
     * @return 不可变投影；数值不得被字符串脱敏隐式转换，隐藏字段不返回
     */
    Map<String,Object> project(AccessAuthorization.Subject subject,String resource,Map<String,?> values);

    /**
     * 投影已授权记录并返回限制元数据，兼容数值/金额型字段脱敏（数值型 MASKED 输出 null 并在 maskedFields 标明）。
     * @param subject 当前可信主体
     * @param resource 同一对象声明的资源编码
     * @param values 服务端原值，禁止记录日志
     * @return 含值映射、限制映射与已脱敏字段集合的不可变结果
     */
    default ProjectedRecord projectWithMetadata(AccessAuthorization.Subject subject, String resource, Map<String, ?> values) {
        var modes = restrictions(subject, resource);
        var projected = project(subject, resource, values);
        var masked = new java.util.LinkedHashSet<String>();
        modes.forEach((field, mode) -> {
            if (mode == FieldSecurity.Mode.MASKED && values != null && values.containsKey(field)) {
                masked.add(field);
            }
        });
        return new ProjectedRecord(projected, modes, Set.copyOf(masked));
    }

    /**
     * 统一写侧字段限制门禁：拒绝修改任何 READ_ONLY / MASKED / HIDDEN 字段，并阻断脱敏占位符回写污染原文。
     * 未包含在 {@code submittedFields} 中的字段视为缺省保留原值；对 READ_ONLY 字段原样回传相同值允许幂等通过，
     * 对 MASKED/HIDDEN 字段凡提交变化、清空或脱敏占位符一律拒绝。
     * @param subject 当前可信主体
     * @param resource 目录中的稳定资源名
     * @param submittedFields 本次写请求实际提交的字段集合（key 为声明字段名，value 可为 null）
     * @param currentValues 服务端从权威存储重读的原值映射，新增场景传空映射
     * @throws SecurityException 违反字段写限制时抛出 {@code DATA_FIELD_WRITE_DENIED}
     */
    default void assertWritable(AccessAuthorization.Subject subject, String resource,
                                Map<String, ?> submittedFields, Map<String, ?> currentValues) {
        if (submittedFields == null || submittedFields.isEmpty()) return;
        var modes = restrictions(subject, resource);
        if (modes.isEmpty()) return;
        var existing = currentValues == null ? Map.<String, Object>of() : currentValues;
        for (var entry : submittedFields.entrySet()) {
            String field = entry.getKey();
            FieldSecurity.Mode mode = modes.get(field);
            if (mode == null) continue;
            Object submitted = entry.getValue();
            Object current = existing.get(field);
            if (mode == FieldSecurity.Mode.HIDDEN) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
            if (FieldSecurity.looksMaskedPlaceholder(null, submitted, current)) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
            if (!Objects.equals(submitted, current)) {
                throw new SecurityException("DATA_FIELD_WRITE_DENIED");
            }
        }
    }

    /**
     * 递归处理响应中的记录、分页、集合和映射；字段目录与策略从统一端口读取。
     * @param subject 可信执行主体，租户身份不能由响应值推导
     * @param value 服务端原始响应，不得记录其中的敏感值
     * @return 同结构的新对象，原对象不被修改，受限原文不会进入响应
     */
    <T> T protect(AccessAuthorization.Subject subject,T value);
}
