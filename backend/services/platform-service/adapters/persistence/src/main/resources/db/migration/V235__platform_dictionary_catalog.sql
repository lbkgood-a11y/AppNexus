-- 平台共享字典的基础目录。租户历史记录及引用继续使用原主键。
CREATE TABLE platform_dictionary (
 id BINARY(16) NOT NULL PRIMARY KEY COMMENT '平台字典主键',
 code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '平台内永久唯一的字典编码',
 name VARCHAR(100) NOT NULL COMMENT '平台默认显示名称',
 description VARCHAR(500) NULL COMMENT '平台字典说明',
 status VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT '平台字典状态',
 sort_order INT NOT NULL DEFAULT 100 COMMENT '显示顺序，范围 0 至 9999',
 version BIGINT NOT NULL DEFAULT 0 COMMENT '并发更新版本',
 created_by BINARY(16) NULL COMMENT '实际创建账号，系统初始化时为空',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
 updated_by BINARY(16) NULL COMMENT '实际修改账号，系统初始化时为空',
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间',
 UNIQUE KEY uk_platform_dictionary_code (code),
 CHECK (status IN ('ENABLED','DISABLED')),
 CHECK (sort_order BETWEEN 0 AND 9999)
);

-- 平台基础项使用独立身份，业务值按字符串存储以保留前导零。
CREATE TABLE platform_dictionary_item (
 id BINARY(16) NOT NULL PRIMARY KEY COMMENT '平台字典项主键',
 dictionary_id BINARY(16) NOT NULL COMMENT '所属平台字典主键',
 parent_id BINARY(16) NULL COMMENT '同一字典的上级项主键，顶层为空',
 code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '字典内永久唯一的项编码',
 item_value VARCHAR(100) NOT NULL COMMENT '写入业务记录的稳定值',
 name VARCHAR(100) NOT NULL COMMENT '平台默认显示名称',
 description VARCHAR(500) NULL COMMENT '平台字典项说明',
 status VARCHAR(16) NOT NULL DEFAULT 'ENABLED' COMMENT '平台字典项状态',
 sort_order INT NOT NULL DEFAULT 100 COMMENT '显示顺序，范围 0 至 9999',
 version BIGINT NOT NULL DEFAULT 0 COMMENT '并发更新版本',
 created_by BINARY(16) NULL COMMENT '实际创建账号，系统初始化时为空',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
 updated_by BINARY(16) NULL COMMENT '实际修改账号，系统初始化时为空',
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 修改时间',
 UNIQUE KEY uk_platform_dictionary_item_code (dictionary_id,code),
 UNIQUE KEY uk_platform_dictionary_item_value (dictionary_id,item_value),
 UNIQUE KEY uk_platform_dictionary_item_identity (dictionary_id,id),
 CONSTRAINT fk_platform_dictionary_item_dictionary FOREIGN KEY (dictionary_id) REFERENCES platform_dictionary(id),
 CONSTRAINT fk_platform_dictionary_item_parent FOREIGN KEY (dictionary_id,parent_id) REFERENCES platform_dictionary_item(dictionary_id,id),
 CHECK (status IN ('ENABLED','DISABLED')),
 CHECK (sort_order BETWEEN 0 AND 9999)
);

-- 现有租户项保留主键和引用；平台关联为空表示该项仍由租户独立维护。
ALTER TABLE tenant_dictionary_item
 ADD COLUMN platform_item_id BINARY(16) NULL COMMENT '对应的平台基础项主键，租户扩展为空',
 ADD COLUMN platform_name_override VARCHAR(100) NULL COMMENT '租户覆盖的平台项显示名称，空值表示继承平台名称',
 ADD CONSTRAINT fk_tenant_dictionary_platform_item FOREIGN KEY (platform_item_id) REFERENCES platform_dictionary_item(id),
 ADD UNIQUE KEY uk_tenant_dictionary_platform_item (tenant_id,platform_item_id),
 ADD CONSTRAINT ck_tenant_dictionary_platform_override CHECK (platform_item_id IS NOT NULL OR platform_name_override IS NULL);
