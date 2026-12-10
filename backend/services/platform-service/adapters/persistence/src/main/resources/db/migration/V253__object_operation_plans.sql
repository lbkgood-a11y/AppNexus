-- 操作编排与同步创建规则相互独立；只存契约配置和稳定引用，投递由平台 Outbox 负责。
CREATE TABLE business_object_operation_plan (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '发布版本唯一键',
    tenant_id BINARY(16) NOT NULL COMMENT '认证上下文的租户',
    source_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源对象编码',
    source_op VARCHAR(32) COLLATE utf8mb4_bin NOT NULL COMMENT '来源操作',
    revision BIGINT NOT NULL COMMENT '从零递增的发布版本',
    plan_json JSON NOT NULL COMMENT '校验后的条件分支与字段映射，不含记录原文',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统执行无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '可信最后操作账号，系统执行无账号时为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 修改时间',
    UNIQUE KEY uk_operation_revision(tenant_id,source_type,source_op,revision)
) DEFAULT CHARSET=utf8mb4;

CREATE TABLE business_object_action_job (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '独立目标执行键',
    tenant_id BINARY(16) NOT NULL COMMENT '来源真实租户',
    event_id BINARY(16) NOT NULL COMMENT '平台可靠事件键',
    actor_id BINARY(16) NOT NULL COMMENT '原操作账号，执行前重新授权',
    member_id BINARY(16) NOT NULL COMMENT '提交时成员标识，重新加入租户不能恢复旧委托',
    source_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源对象',
    source_op VARCHAR(32) COLLATE utf8mb4_bin NOT NULL COMMENT '来源操作',
    source_id BINARY(16) NOT NULL COMMENT '实际来源记录标识',
    source_version BIGINT NOT NULL COMMENT '已提交来源业务版本',
    revision BIGINT NOT NULL COMMENT '冻结的操作规则修订号',
    branch_key VARCHAR(32) COLLATE utf8mb4_bin NOT NULL COMMENT '同一来源内的稳定分支键',
    target_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '目标对象',
    target_op VARCHAR(32) COLLATE utf8mb4_bin NOT NULL COMMENT '目标操作',
    target_id BINARY(16) NULL COMMENT '成功后绑定的真实目标标识，不能由页面指定',
    target_version BIGINT NULL COMMENT '成功后的目标版本，拒绝覆盖独立编辑',
    result_code VARCHAR(32) NOT NULL DEFAULT 'QUEUED' COMMENT '排队、成功或取消原因；技术失败由平台投递记录判定',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统执行无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '可信最后操作账号，系统执行无账号时为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成 UTC 修改时间',
    UNIQUE KEY uk_action_event(tenant_id,event_id),
    UNIQUE KEY uk_action_branch(tenant_id,source_type,source_id,source_version,source_op,branch_key),
    KEY ix_action_record(tenant_id,source_type,source_id,branch_key,target_type,source_version),
    KEY ix_action_recent(tenant_id,source_type,created_at)
) DEFAULT CHARSET=utf8mb4;
