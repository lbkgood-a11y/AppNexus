-- 统一写操作审计表：按请求粒度记录平台管理与租户业务写操作的最小脱敏元数据，不保存请求正文或凭据。
CREATE TABLE write_operation_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '内部写操作审计事件主键',
    tenant_id BINARY(16) NULL COMMENT '可信当前租户标识；平台写操作为空',
    actor_id BINARY(16) NOT NULL COMMENT '服务端认证的真实操作者账号标识',
    operation_id VARCHAR(96) NOT NULL COMMENT '统一业务操作标识，来自接口登记的稳定操作编码',
    http_method VARCHAR(10) NOT NULL COMMENT '实际 HTTP 写操作方法（POST、PUT、PATCH、DELETE）',
    route_pattern VARCHAR(200) NOT NULL COMMENT 'Spring MVC 匹配路由模板，不含路径参数原值与查询字符串',
    target_id VARCHAR(128) NULL COMMENT '受控白名单路径标识参数摘要，不记录令牌或敏感载荷',
    request_key BINARY(16) NOT NULL COMMENT '服务端请求唯一键，同一请求仅保存一条写操作审计记录',
    trace_id VARCHAR(32) NOT NULL COMMENT '与 HTTP 响应头及链路追踪共享的 32 位小写追踪编号',
    outcome VARCHAR(32) NOT NULL COMMENT '写操作结果分类：COMMITTED、PERMISSION_DENIED、BUSINESS_FAILURE、EXECUTION_EXCEPTION',
    reason_code VARCHAR(96) NULL COMMENT '失败时的公开原因码或稳定兜底码；提交成功时为空',
    response_status INT NOT NULL COMMENT '实际 HTTP 响应状态码，范围为 200 至 599',
    response_time_ms BIGINT NOT NULL COMMENT '服务端处理耗时，单位毫秒，非负',
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '写操作审计入库的 UTC 时间',
    created_by BINARY(16) NOT NULL COMMENT '记录创建账号，与服务端认证操作者一致',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录创建 UTC 时间',
    updated_by BINARY(16) NOT NULL COMMENT '最后更新账号，追加审计表与创建账号一致',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最后更新 UTC 时间，追加审计表与创建时间一致',
    UNIQUE KEY uk_write_op_audit_request (request_key),
    KEY ix_write_op_audit_tenant_trace (tenant_id, trace_id),
    KEY ix_write_op_audit_tenant_time (tenant_id, occurred_at),
    CONSTRAINT ck_write_op_audit_method CHECK (http_method IN ('POST', 'PUT', 'PATCH', 'DELETE')),
    CONSTRAINT ck_write_op_audit_outcome CHECK (
        (outcome = 'COMMITTED' AND response_status BETWEEN 200 AND 299 AND reason_code IS NULL) OR
        (outcome = 'PERMISSION_DENIED' AND response_status IN (401, 403) AND reason_code IS NOT NULL) OR
        (outcome = 'BUSINESS_FAILURE' AND response_status BETWEEN 400 AND 499 AND response_status NOT IN (401, 403) AND reason_code IS NOT NULL) OR
        (outcome = 'EXECUTION_EXCEPTION' AND response_status BETWEEN 500 AND 599 AND reason_code IS NOT NULL)
    ),
    CONSTRAINT ck_write_op_audit_time CHECK (response_time_ms >= 0)
) COMMENT = '统一写操作审计表：记录平台管理与租户业务写操作的脱敏元数据';
