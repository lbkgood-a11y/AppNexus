-- 新增共享字典和基础项各有独立平台许可，默认仅授予系统平台超级管理员。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description) VALUES
(UUID_TO_BIN('019a65d0-0240-7000-8000-000000000001'),'PLATFORM',
 'platform.dictionary:create','platform.dictionary','create','新增共享字典','Create shared dictionary','创建共享字典及租户容器'),
(UUID_TO_BIN('019a65d0-0240-7000-8000-000000000002'),'PLATFORM',
 'platform.dictionary:item_create','platform.dictionary','item_create','新增基础项','Create base item','发布共享顶层基础项及其租户关联');

INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT r.id,p.id,'PLATFORM',COALESCE(b.account_id,0x00000000000000000000000000000000),b.account_id,b.account_id
FROM access_role r JOIN access_permission p
 ON p.code IN ('platform.dictionary:create','platform.dictionary:item_create') AND p.scope_type='PLATFORM'
LEFT JOIN platform_administrator_bootstrap b ON b.slot=1
WHERE r.system_key='PLATFORM_SUPER_ADMIN' AND r.scope_type='PLATFORM';
