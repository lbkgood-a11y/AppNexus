-- 历史投递无可靠父级信息，保留 NULL，不倒推关联、不重放。
ALTER TABLE business_object_action_job
    ADD COLUMN trace_id BINARY(16) NULL COMMENT '本次跨对象链路 UUID，由服务端生成',
    ADD COLUMN batch_id BINARY(16) NULL COMMENT '来源操作执行批次，同一批次按级别汇聚',
    ADD COLUMN parent_event_id BINARY(16) NULL COMMENT '引发当前批次的父事件，补偿时指向需撤销的原事件',
    ADD COLUMN stage_no TINYINT NOT NULL DEFAULT 1 COMMENT '正常阶段为 1 至 4，补偿为 0',
    ADD COLUMN undo_enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '发布时显式开启新建记录停用补偿',
    ADD KEY ix_action_trace (tenant_id,trace_id,created_at,id),
    ADD KEY ix_action_batch (tenant_id,batch_id,stage_no);

CREATE TABLE business_object_action_batch (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '一次来源操作的全局批次 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '来源操作真实租户',
    trace_id BINARY(16) NOT NULL COMMENT '根链路 UUID',
    stage_no TINYINT NOT NULL COMMENT '活动级别，0 表示补偿',
    remaining INT NOT NULL COMMENT '当前级未结束的命中分支数，最小为零',
    failed INT NOT NULL DEFAULT 0 COMMENT '当前级失败或未完成分支数',
    state VARCHAR(24) NOT NULL COMMENT '运行、已汇聚、补偿中、已补偿或人工检查',
    created_by BINARY(16) NULL COMMENT '可信来源操作账号，无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '最后执行账号，后台系统执行时允许为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 修改时间',
    KEY ix_action_batch_trace (tenant_id,trace_id)
) DEFAULT CHARSET=utf8mb4;
