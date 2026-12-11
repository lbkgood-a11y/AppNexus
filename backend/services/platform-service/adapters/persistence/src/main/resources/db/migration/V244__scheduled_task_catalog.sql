-- 平台任务目录。执行目标来自应用注册，禁止在目录保存脚本、SQL 或调用地址。
CREATE TABLE scheduled_task_catalog (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '平台目录条目 UUID',
    code VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '目录稳定编码，发布后保持不变',
    name_zh VARCHAR(120) NOT NULL COMMENT '租户可见中文名称',
    name_en VARCHAR(120) NOT NULL COMMENT '租户可见英文名称',
    target_key VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '应用已注册且有执行器的目标标识',
    target_version INT UNSIGNED NOT NULL COMMENT '已注册目标契约版本，最小值 1',
    default_parameters JSON NOT NULL COMMENT '与目标契约匹配的默认参数对象，禁止保存凭据',
    enabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否允许租户选择及执行，创建时默认关闭',
    revision BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '平台配置的并发修订号，创建时为 1',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统迁移时可为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，系统迁移时可为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的最近修改 UTC 时间',
    UNIQUE KEY uk_scheduled_task_catalog_code (code),
    CONSTRAINT ck_scheduled_task_catalog_version CHECK (target_version > 0 AND revision > 0),
    CONSTRAINT ck_scheduled_task_catalog_parameters CHECK (JSON_TYPE(default_parameters) = 'OBJECT')
);

-- 每条绑定仅用于开放目录选项。业务权限继续由目标所属的统一授权用例决定。
CREATE TABLE scheduled_task_catalog_tenant (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '目录与租户开放关系 UUID',
    catalog_id BINARY(16) NOT NULL COMMENT '平台任务目录条目 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '获准选择该目录项的租户 UUID',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统迁移时可为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的创建 UTC 时间',
    updated_by BINARY(16) NULL COMMENT '可信修改账号，系统迁移时可为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的最近修改 UTC 时间',
    UNIQUE KEY uk_scheduled_task_catalog_tenant (catalog_id, tenant_id),
    KEY ix_scheduled_task_catalog_visible (tenant_id, catalog_id),
    CONSTRAINT fk_scheduled_task_catalog_tenant_entry FOREIGN KEY (catalog_id) REFERENCES scheduled_task_catalog(id),
    CONSTRAINT fk_scheduled_task_catalog_tenant_owner FOREIGN KEY (tenant_id) REFERENCES platform_tenant(id)
);
-- 原有内置检查计划保留空目录引用。选择目录的新计划以外键保持目录引用完整，应用复核开放范围和注册版本。
ALTER TABLE scheduled_task_plan
    ADD COLUMN catalog_id BINARY(16) NULL COMMENT '创建或编辑时选定的任务目录条目，旧计划可为空',
    ADD CONSTRAINT fk_scheduled_plan_catalog FOREIGN KEY (catalog_id) REFERENCES scheduled_task_catalog(id);
