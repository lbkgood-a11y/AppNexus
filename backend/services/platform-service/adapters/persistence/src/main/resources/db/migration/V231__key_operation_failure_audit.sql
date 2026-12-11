-- 已验证身份的关键操作失败事实，与已提交的业务审计分别持久化。
CREATE TABLE request_failure_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '内部事件主键',
    tenant_id BINARY(16) NULL COMMENT '可信当前租户；平台与代管尝试为空',
    actor_id BINARY(16) NOT NULL COMMENT '已认证的真实操作者账号',
    action VARCHAR(96) NOT NULL COMMENT '统一操作目录中的稳定操作标识',
    request_key BINARY(16) NOT NULL COMMENT '服务端请求键，同一次尝试只保存一条',
    trace_id VARCHAR(32) NOT NULL COMMENT '与 HTTP 响应及调用链共享的追踪编号',
    outcome VARCHAR(32) NOT NULL COMMENT '权限拒绝、业务失败或执行异常分类',
    reason_code VARCHAR(96) NOT NULL COMMENT '响应公开原因码或稳定的兜底分类码',
    response_status INT NOT NULL COMMENT 'HTTP 响应状态，范围为 400 至 599',
    response_time_ms BIGINT NOT NULL COMMENT '服务端 API 处理耗时，单位毫秒',
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '失败事件记录的 UTC 时间',
    created_by BINARY(16) NOT NULL COMMENT '失败请求的已认证账号',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '入库 UTC 时间',
    updated_by BINARY(16) NOT NULL COMMENT '最后更新账号；追加记录与创建账号相同',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最后更新 UTC 时间；追加记录与创建时间语义相同',
    UNIQUE KEY uk_failure_audit_request (request_key),
    KEY ix_failure_audit_tenant_trace (tenant_id, trace_id),
    KEY ix_failure_audit_tenant_time (tenant_id, occurred_at),
    CONSTRAINT ck_failure_audit_scope CHECK (
        (tenant_id IS NULL AND action IN ('Account.rolesReplace', 'TenantMember.rolesReplaceManaged')) OR
        (tenant_id IS NOT NULL AND action IN ('TenantParameter.save', 'TenantMember.rolesReplace'))
    ),
    CONSTRAINT ck_failure_audit_outcome CHECK (
        (outcome='PERMISSION_DENIED' AND response_status IN (401,403)) OR
        (outcome='BUSINESS_FAILURE' AND response_status BETWEEN 400 AND 499 AND response_status NOT IN (401,403)) OR
        (outcome='EXECUTION_EXCEPTION' AND response_status BETWEEN 500 AND 599)
    ),
    CONSTRAINT ck_failure_audit_time CHECK (response_time_ms >= 0)
);
