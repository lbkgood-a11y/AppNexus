-- 每次发布追加不可变快照。规则仅在来源记录首次创建时触发，不追溯历史。
CREATE TABLE business_object_creation_plan (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '发布快照唯一标识',
    tenant_id BINARY(16) NOT NULL COMMENT '认证上下文中的可信租户',
    object_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '来源对象唯一编码',
    revision BIGINT NOT NULL COMMENT '按租户及来源递增，首次发布为零',
    enabled BOOLEAN NOT NULL COMMENT '当前版本启用标志，未发布时不执行',
    target_type VARCHAR(64) COLLATE utf8mb4_bin NOT NULL COMMENT '目标对象，操作固定为声明开放的创建操作',
    source_version INT NOT NULL COMMENT '来源声明版本，变更后阻止旧映射执行',
    target_version INT NOT NULL COMMENT '目标声明版本，变更后须重新发布',
    mapping_json JSON NOT NULL COMMENT '已校验的目标字段到来源字段键映射，不含记录值',
    code_suffix VARCHAR(16) NOT NULL COMMENT '目标编码固定后缀，最多十六字符，空串表示原样',
    name_suffix VARCHAR(40) NOT NULL COMMENT '目标名称固定后缀，最多四十字符，空串表示原样',
    created_by BINARY(16) NULL COMMENT '认证上下文中的实际发布账号，无账号时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '不可变快照最后修改账号，与创建账号相同',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 最后修改时间',
    UNIQUE KEY uk_creation_plan (tenant_id,object_type,revision)
) DEFAULT CHARSET=utf8mb4;
