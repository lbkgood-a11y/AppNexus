-- 旧计划继续沿用原触发语义。库存快照以固定本地分钟和明确的受委托账号运行。
ALTER TABLE scheduled_task_plan
    ADD COLUMN run_account_id BINARY(16) NULL COMMENT '仓库读取的可信委托账号，仅库存快照计划使用',
    ADD COLUMN warehouse_id BINARY(16) NULL COMMENT '已由所属仓储授权校验的仓库 UUID，仅库存快照计划使用',
    ADD COLUMN daily_time VARCHAR(5) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT 'HH:mm 格式的当地每日触发时间，仅每日计划使用',
    DROP CHECK ck_scheduled_plan_rule,
    ADD CONSTRAINT ck_scheduled_plan_rule CHECK (
        (trigger_kind = 'ONCE' AND starts_at IS NOT NULL AND interval_minutes IS NULL AND cron_expression IS NULL AND daily_time IS NULL)
        OR (trigger_kind = 'INTERVAL' AND starts_at IS NOT NULL AND interval_minutes IS NOT NULL AND interval_minutes > 0
            AND cron_expression IS NULL AND daily_time IS NULL)
        OR (trigger_kind = 'CRON' AND starts_at IS NULL AND interval_minutes IS NULL AND cron_expression IS NOT NULL AND daily_time IS NULL)
        OR (trigger_kind = 'DAILY' AND starts_at IS NULL AND interval_minutes IS NULL AND cron_expression IS NULL
            AND daily_time IS NOT NULL AND warehouse_id IS NOT NULL AND run_account_id IS NOT NULL AND catalog_id IS NOT NULL)
    );
