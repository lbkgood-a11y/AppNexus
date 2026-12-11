-- 平台共享字典查询只授予系统平台超级管理员；其他角色通过统一授权显式分配。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES (UUID_TO_BIN('019a65d0-0237-7000-8000-000000000001'),'PLATFORM',
 'platform.dictionary:read','platform.dictionary','read','查询共享业务字典','Read shared business dictionaries',
 '查询平台共享字典及基础项，不包含租户扩展数据');

INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT r.id,p.id,'PLATFORM',COALESCE(b.account_id,0x00000000000000000000000000000000),b.account_id,b.account_id
FROM access_role r JOIN access_permission p ON p.code='platform.dictionary:read' AND p.scope_type='PLATFORM'
LEFT JOIN platform_administrator_bootstrap b ON b.slot=1
WHERE r.system_key='PLATFORM_SUPER_ADMIN' AND r.scope_type='PLATFORM';
