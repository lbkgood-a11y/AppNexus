-- 平台字典基础项的维护权限由系统平台超级管理员默认持有。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES (UUID_TO_BIN('019a65d0-0238-7000-8000-000000000001'),'PLATFORM',
 'platform.dictionary:item_update','platform.dictionary','item_update','修改基础项默认名称',
 'Rename base dictionary item','修改继承名称，保留租户覆盖和稳定业务值');

INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT r.id,p.id,'PLATFORM',COALESCE(b.account_id,0x00000000000000000000000000000000),b.account_id,b.account_id
FROM access_role r JOIN access_permission p ON p.code='platform.dictionary:item_update' AND p.scope_type='PLATFORM'
LEFT JOIN platform_administrator_bootstrap b ON b.slot=1
WHERE r.system_key='PLATFORM_SUPER_ADMIN' AND r.scope_type='PLATFORM';
