-- 共享字典和基础项的状态历史由同一平台对象拥有；历史只随成功变化写入。
CREATE TABLE platform_dictionary_status_history (
 id BINARY(16) NOT NULL PRIMARY KEY COMMENT '状态历史主键',
 dictionary_id BINARY(16) NOT NULL COMMENT '共享字典主键',
 item_id BINARY(16) NULL COMMENT '基础项主键，为空表示字典本身',
 old_status VARCHAR(16) NOT NULL COMMENT '变化前状态',
 new_status VARCHAR(16) NOT NULL COMMENT '变化后状态',
 result_version BIGINT NOT NULL COMMENT '变化后的并发版本',
 created_by BINARY(16) NOT NULL COMMENT '实际执行状态变化的认证账号',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 变化时间',
 updated_by BINARY(16) NOT NULL COMMENT '不可变历史的创建账号',
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '不可变历史的 UTC 创建时间',
 INDEX ix_platform_dictionary_status_history(dictionary_id,item_id,created_at,id),
 CONSTRAINT fk_dictionary_status_history_dictionary FOREIGN KEY(dictionary_id) REFERENCES platform_dictionary(id),
 CONSTRAINT fk_dictionary_status_history_item FOREIGN KEY(dictionary_id,item_id) REFERENCES platform_dictionary_item(dictionary_id,id),
 CHECK (old_status IN ('ENABLED','DISABLED') AND new_status IN ('ENABLED','DISABLED') AND old_status<>new_status)
);

-- 启停是独立操作，默认只给系统平台超级管理员。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES (UUID_TO_BIN('019a65d0-0241-7000-8000-000000000001'),'PLATFORM',
 'platform.dictionary:set_status','platform.dictionary','set_status','启停共享字典和基础项','Change shared dictionary state',
 '独立变更共享字典或基础项状态并保留历史');
INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT r.id,p.id,'PLATFORM',COALESCE(b.account_id,0x00000000000000000000000000000000),b.account_id,b.account_id
FROM access_role r JOIN access_permission p ON p.code='platform.dictionary:set_status' AND p.scope_type='PLATFORM'
LEFT JOIN platform_administrator_bootstrap b ON b.slot=1
WHERE r.system_key='PLATFORM_SUPER_ADMIN' AND r.scope_type='PLATFORM';
