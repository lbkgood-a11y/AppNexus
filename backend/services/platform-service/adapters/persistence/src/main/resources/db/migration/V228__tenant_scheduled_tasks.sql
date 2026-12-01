-- 租户调度存储。计划、执行和尝试独立审计，执行保留触发时的配置快照。
CREATE TABLE scheduled_task_plan (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '计划 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '可信租户 UUID',
    name VARCHAR(120) NOT NULL COMMENT '租户内展示名称',
    description VARCHAR(500) NOT NULL DEFAULT '' COMMENT '计划说明，默认空',
    enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否自动触发，新建默认暂停',
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '配置修订号，从 1 开始，扫描推进不增加修订号',
    target_type VARCHAR(24) NOT NULL COMMENT '受控目标类别，取值 ACTION 或 WORKFLOW',
    target_key VARCHAR(160) NOT NULL COMMENT '目标公开契约标识',
    target_version INT UNSIGNED NOT NULL COMMENT '固定目标契约版本，从 1 开始',
    parameters JSON NOT NULL COMMENT '版本化目标参数，仅存受控引用和结构化输入',
    trigger_kind VARCHAR(12) NOT NULL COMMENT '计划类型，取值 ONCE、INTERVAL 或 CRON',
    time_zone VARCHAR(64) NOT NULL COMMENT 'IANA 计划时区',
    starts_at TIMESTAMP(6) NULL COMMENT '单次执行时刻或固定间隔锚点，UTC',
    interval_minutes INT UNSIGNED NULL COMMENT '固定间隔分钟数，最小值 1，仅间隔计划使用',
    cron_expression VARCHAR(120) NULL COMMENT '分钟粒度 Quartz Cron，仅 Cron 计划使用',
    next_trigger_at TIMESTAMP(6) NULL COMMENT '尚未处理的下一触发时刻，UTC，暂停或执行完成后可为空',
    catch_up_seconds INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '漏跑补跑窗口秒数，默认 0 表示跳过',
    timeout_seconds INT UNSIGNED NOT NULL COMMENT '单次尝试等待上限，单位秒，由目标和部署限制',
    max_retries INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '最大自动重试次数，默认 0',
    retry_delay_seconds INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '自动重试等待秒数，默认 0，未开启重试时不使用',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统执行时可为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，系统执行时可为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的最近修改 UTC 时间',
    UNIQUE KEY uk_scheduled_plan_tenant_id (tenant_id,id),
    KEY ix_scheduled_plan_due (enabled,next_trigger_at,id),
    KEY ix_scheduled_plan_tenant_created (tenant_id,created_at,id),
    CONSTRAINT ck_scheduled_plan_rule CHECK (
        (trigger_kind = 'ONCE' AND starts_at IS NOT NULL AND interval_minutes IS NULL AND cron_expression IS NULL)
        OR (trigger_kind = 'INTERVAL' AND starts_at IS NOT NULL AND interval_minutes IS NOT NULL
            AND interval_minutes > 0 AND cron_expression IS NULL)
        OR (trigger_kind = 'CRON' AND starts_at IS NULL AND interval_minutes IS NULL AND cron_expression IS NOT NULL)
    ),
    CONSTRAINT ck_scheduled_plan_limits CHECK (revision > 0 AND target_version > 0 AND timeout_seconds > 0
        AND (max_retries = 0 OR retry_delay_seconds > 0)),
    CONSTRAINT ck_scheduled_plan_target CHECK (target_type IN ('ACTION','WORKFLOW'))
);

CREATE TABLE scheduled_task_execution (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '执行 UUID，目标幂等键',
    tenant_id BINARY(16) NOT NULL COMMENT '可信租户 UUID',
    plan_id BINARY(16) NOT NULL COMMENT '同租户计划 UUID',
    plan_revision BIGINT UNSIGNED NOT NULL COMMENT '触发时的计划修订号',
    trigger_source VARCHAR(12) NOT NULL COMMENT '触发来源，取值 SCHEDULE 或 MANUAL',
    scheduled_at TIMESTAMP(6) NULL COMMENT '原自动触发时刻 UTC，立即执行为空',
    skipped_from TIMESTAMP(6) NULL COMMENT '合并跳过区间的起点 UTC，单时点或正常执行可为空',
    requested_by BINARY(16) NULL COMMENT '立即执行的可信发起账号，自动触发为空',
    request_key BINARY(16) NULL COMMENT '立即执行请求 UUID，自动触发为空',
    request_fingerprint BINARY(32) NULL COMMENT '立即执行请求意图的 SHA-256 摘要，自动触发为空',
    configuration_snapshot JSON NOT NULL COMMENT '触发时不可变目标、参数、原规则和失败策略',
    status VARCHAR(16) NOT NULL COMMENT '待领取、执行中、待重试、待核实、成功、失败或已跳过',
    available_at TIMESTAMP(6) NULL COMMENT '首次领取或重试最早可领取 UTC 时间',
    lease_token BINARY(16) NULL COMMENT '领取随机令牌，仅执行器可见',
    lease_until TIMESTAMP(6) NULL COMMENT '领取租约 UTC 截止时间',
    started_at TIMESTAMP(6) NULL COMMENT '首次领取 UTC 时间',
    finished_at TIMESTAMP(6) NULL COMMENT '执行进入终态的 UTC 时间',
    result_reference JSON NULL COMMENT '目标返回的受权业务结果类型和标识',
    failure_code VARCHAR(64) NULL COMMENT '受控失败码或跳过原因码',
    created_by BINARY(16) NULL COMMENT '可信创建账号，自动触发为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，系统执行时可为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的最近修改 UTC 时间',
    active_plan_id BINARY(16) GENERATED ALWAYS AS (
        CASE WHEN status IN ('PENDING','RUNNING','RETRY_WAIT','REVIEW') THEN plan_id END
    ) STORED COMMENT '活动执行占用的计划 UUID，终态为空并释放名额',
    UNIQUE KEY uk_scheduled_execution_tenant_id (tenant_id,id),
    UNIQUE KEY uk_scheduled_execution_tick (tenant_id,plan_id,scheduled_at),
    UNIQUE KEY uk_scheduled_execution_request (tenant_id,plan_id,requested_by,request_key),
    UNIQUE KEY uk_scheduled_execution_active (tenant_id,active_plan_id),
    KEY ix_scheduled_execution_claim (status,available_at,id),
    KEY ix_scheduled_execution_lease (status,lease_until,id),
    KEY ix_scheduled_execution_history (tenant_id,plan_id,created_at,id),
    CONSTRAINT fk_scheduled_execution_plan FOREIGN KEY (tenant_id,plan_id) REFERENCES scheduled_task_plan (tenant_id,id),
    CONSTRAINT ck_scheduled_execution_source CHECK (
        (trigger_source = 'SCHEDULE' AND scheduled_at IS NOT NULL AND requested_by IS NULL
            AND request_key IS NULL AND request_fingerprint IS NULL)
        OR (trigger_source = 'MANUAL' AND scheduled_at IS NULL AND requested_by IS NOT NULL
            AND request_key IS NOT NULL AND request_fingerprint IS NOT NULL)
    ),
    CONSTRAINT ck_scheduled_execution_status CHECK (
        status IN ('PENDING','RUNNING','RETRY_WAIT','REVIEW','SUCCEEDED','FAILED','SKIPPED'))
);

CREATE TABLE scheduled_task_attempt (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '尝试 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '可信租户 UUID',
    execution_id BINARY(16) NOT NULL COMMENT '所属同租户执行 UUID',
    attempt_no INT UNSIGNED NOT NULL COMMENT '同一执行的尝试序号，从 1 开始',
    retry_source VARCHAR(12) NOT NULL COMMENT '尝试来源，取值 INITIAL、AUTO 或 MANUAL',
    requested_by BINARY(16) NULL COMMENT '人工重试的可信请求账号，其余为空',
    started_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的领取 UTC 时间',
    finished_at TIMESTAMP(6) NULL COMMENT '尝试结束 UTC 时间',
    outcome VARCHAR(16) NOT NULL COMMENT '尝试结果，领取时为 RUNNING',
    failure_code VARCHAR(64) NULL COMMENT '受控失败码',
    error_summary VARCHAR(500) NULL COMMENT '受控脱敏摘要，仅授权查询可读',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统执行时可为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，系统执行时可为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的最近修改 UTC 时间',
    UNIQUE KEY uk_scheduled_attempt_order (tenant_id,execution_id,attempt_no),
    CONSTRAINT fk_scheduled_attempt_execution FOREIGN KEY (tenant_id,execution_id)
        REFERENCES scheduled_task_execution (tenant_id,id),
    CONSTRAINT ck_scheduled_attempt_source CHECK (
        attempt_no > 0 AND ((retry_source = 'MANUAL' AND requested_by IS NOT NULL)
            OR (retry_source IN ('INITIAL','AUTO') AND requested_by IS NULL)))
);
