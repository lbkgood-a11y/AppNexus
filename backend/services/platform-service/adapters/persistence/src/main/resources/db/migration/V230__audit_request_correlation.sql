-- 扩展现有审计记录。历史行缺少可信请求数据，关联字段保留 NULL。
ALTER TABLE tenant_parameter_audit
    ADD COLUMN trace_id VARCHAR(32) NULL COMMENT 'HTTP 请求的 OpenTelemetry 追踪编号',
    ADD COLUMN request_key BINARY(16) NULL COMMENT '服务端请求键，用于精确关联同一次 HTTP 响应',
    ADD COLUMN response_time_ms BIGINT NULL COMMENT '服务端 HTTP 请求处理耗时，毫秒',
    ADD COLUMN response_status INT NULL COMMENT '服务端 HTTP 响应状态码',
    ADD INDEX ix_parameter_audit_trace (trace_id),
    ADD INDEX ix_parameter_audit_request (request_key);

ALTER TABLE access_authorization_audit
    ADD COLUMN trace_id VARCHAR(32) NULL COMMENT 'HTTP 请求的 OpenTelemetry 追踪编号',
    ADD COLUMN request_key BINARY(16) NULL COMMENT '服务端请求键，用于精确关联同一次 HTTP 响应',
    ADD COLUMN response_time_ms BIGINT NULL COMMENT '服务端 HTTP 请求处理耗时，毫秒',
    ADD COLUMN response_status INT NULL COMMENT '服务端 HTTP 响应状态码',
    ADD INDEX ix_authorization_audit_trace (trace_id),
    ADD INDEX ix_authorization_audit_request (request_key);

ALTER TABLE integration_call_audit
    ADD COLUMN request_key BINARY(16) NULL COMMENT '服务端请求键，用于精确关联同一次 HTTP 响应',
    ADD COLUMN response_time_ms BIGINT NULL COMMENT '服务端 HTTP 请求处理耗时，毫秒',
    ADD INDEX ix_integration_audit_request (request_key);
