-- 开放关系保留审计记录，撤销开放后保留关系及创建者。
ALTER TABLE scheduled_task_catalog_tenant
    ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否向该租户开放；已有开放关系默认为启用';

-- 目录属于平台管理，维护与读取分别使用统一权限。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description) VALUES
(UUID_TO_BIN('019a65d0-0245-7000-8000-000000000001'),'PLATFORM','platform.scheduledcatalog:read',
 'platform.scheduledcatalog','read','查看任务目录','View task catalog','查看平台任务目录和开放关系。'),
(UUID_TO_BIN('019a65d0-0245-7000-8000-000000000002'),'PLATFORM','platform.scheduledcatalog:manage',
 'platform.scheduledcatalog','manage','维护任务目录','Manage task catalog','创建、启停目录项以及配置租户开放关系。');

-- 仅给内置平台超级管理员默认许可，审计来源沿用平台启动账号。
INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,created_by,updated_by)
SELECT r.id,p.id,'PLATFORM',COALESCE(b.account_id,0x00000000000000000000000000000000),b.account_id,b.account_id
FROM access_role r JOIN access_permission p ON p.resource='platform.scheduledcatalog' AND p.scope_type='PLATFORM'
LEFT JOIN platform_administrator_bootstrap b ON b.slot=1
WHERE r.system_key='PLATFORM_SUPER_ADMIN' AND r.scope_type='PLATFORM';

-- 平台管理菜单通过读取许可显示。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
VALUES(UUID_TO_BIN('019a65d0-0245-7000-8000-000000000003'),UUID_TO_BIN('019a65d0-0027-7000-8000-000000000001'),
 'MENU','builtin.navigation.platform.scheduled-catalog','任务目录','Task catalog','/platform/scheduled-catalog',
 'platform/scheduled-catalog','ri/history-line','platform.scheduledcatalog:read',32,'PLATFORM');
INSERT INTO platform_menu_resource(menu_id,resource_code)
VALUES(UUID_TO_BIN('019a65d0-0245-7000-8000-000000000003'),'platform.scheduledcatalog');
