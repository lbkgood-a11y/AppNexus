-- 为既有平台管理审计补充请求关联，历史行原本缺少可信关联，字段维持 NULL。
ALTER TABLE platform_administration_audit
    ADD COLUMN trace_id VARCHAR(32) NULL COMMENT '服务端 HTTP 请求的 OpenTelemetry 追踪编号',
    ADD COLUMN request_key BINARY(16) NULL COMMENT '单次服务端请求键，与跨请求 traceId 分离',
    ADD COLUMN response_time_ms BIGINT NULL COMMENT '服务端 API 处理耗时，单位毫秒',
    ADD COLUMN response_status INT NULL COMMENT '实际 HTTP 响应状态码',
    ADD INDEX ix_platform_admin_audit_tenant_trace (tenant_id, trace_id),
    ADD INDEX ix_platform_admin_audit_request (request_key);
