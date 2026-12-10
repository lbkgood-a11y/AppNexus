-- 配置、业务补充属性及脱敏日志分表，禁止通过日志读取业务原文。
CREATE TABLE business_object_extension (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '记录唯一标识',
    tenant_id BINARY(16) NOT NULL COMMENT '服务端认证租户',
    object_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源业务对象编码',
    field_key VARCHAR(64) NOT NULL COMMENT '扩展字段键或保留的协作开关',
    field_type VARCHAR(16) NOT NULL COMMENT '字段类型或协作开关状态',
    label VARCHAR(100) NOT NULL COMMENT '字段名称或目标操作',
    revision BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁修订号，首次为零',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '可信最后修改账号',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间',
    UNIQUE KEY uk_extension (tenant_id,object_type,field_key)
) DEFAULT CHARSET=utf8mb4;

CREATE TABLE business_object_link_run (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '记录唯一标识',
    tenant_id BINARY(16) NOT NULL COMMENT '服务端认证租户',
    object_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源业务对象编码',
    request_id BINARY(16) NOT NULL COMMENT '调用方稳定请求键',
    target_operation VARCHAR(140) NOT NULL COMMENT '实际目标操作',
    link_revision BIGINT NOT NULL COMMENT '执行时配置修订号',
    result_code VARCHAR(32) NOT NULL COMMENT '脱敏执行结果，不保存业务原文',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '可信最后修改账号',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间',
    UNIQUE KEY uk_run (tenant_id,object_type,request_id,result_code),
    KEY ix_recent (tenant_id,object_type,created_at)
) DEFAULT CHARSET=utf8mb4;

CREATE TABLE business_object_extension_value (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '记录唯一标识',
    tenant_id BINARY(16) NOT NULL COMMENT '服务端认证租户',
    object_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源业务对象编码',
    record_id BINARY(16) NOT NULL COMMENT '来源业务记录主键',
    field_key VARCHAR(64) NOT NULL COMMENT '不可变字段标识',
    field_value VARCHAR(200) NOT NULL COMMENT '授权用户录入的非敏感补充属性',
    revision BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁修订号',
    created_by BINARY(16) NULL COMMENT '可信创建账号，系统无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '可信最后修改账号',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间',
    UNIQUE KEY uk_ext_value (tenant_id,object_type,record_id,field_key)
) DEFAULT CHARSET=utf8mb4;
