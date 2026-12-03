-- 定时任务独立租户权限，由统一授权目录管理。系统租户管理员获得默认读、改、运行许可。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description) VALUES
(UUID_TO_BIN('019a65d0-0243-7000-8000-000000000001'),'TENANT','configuration.scheduledtask:read',
 'configuration.scheduledtask','read','查看定时任务','View scheduled tasks','查看当前租户的计划及执行记录。'),
(UUID_TO_BIN('019a65d0-0243-7000-8000-000000000002'),'TENANT','configuration.scheduledtask:manage',
 'configuration.scheduledtask','manage','维护定时任务','Manage scheduled tasks','创建、编辑、启停当前租户的任务计划。'),
(UUID_TO_BIN('019a65d0-0243-7000-8000-000000000003'),'TENANT','configuration.scheduledtask:run',
 'configuration.scheduledtask','run','立即执行定时任务','Run scheduled tasks','立即执行当前租户已配置的任务。');

-- 复用已有租户管理员授权来源，并刷新成员授权版本。
INSERT INTO access_role_permission(role_id,permission_id,scope_type,tenant_id,granted_by,created_at,updated_at)
SELECT r.id,p.id,'TENANT',r.tenant_id,prior.granted_by,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6)
FROM access_role r JOIN (SELECT role_id,MIN(granted_by) granted_by FROM access_role_permission GROUP BY role_id) prior
 ON prior.role_id=r.id JOIN access_permission p ON p.resource='configuration.scheduledtask' AND p.scope_type='TENANT'
WHERE r.system_key LIKE 'TENANT_ADMIN:%' AND r.scope_type='TENANT';
INSERT INTO access_member_authorization_permission(tenant_id,member_id,role_id,permission_id,created_at,updated_at)
SELECT g.tenant_id,g.member_id,g.role_id,p.id,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6)
FROM access_member_authorization g JOIN access_role r ON r.id=g.role_id
JOIN access_permission p ON p.resource='configuration.scheduledtask' AND p.scope_type='TENANT'
WHERE r.system_key LIKE 'TENANT_ADMIN:%' AND r.scope_type='TENANT';
UPDATE tenant_member m SET authority_version=authority_version+1,updated_at=CURRENT_TIMESTAMP(6),updated_by=NULL
WHERE EXISTS(SELECT 1 FROM access_member_authorization g JOIN access_role r ON r.id=g.role_id
 WHERE g.tenant_id=m.tenant_id AND g.member_id=m.id AND r.system_key LIKE 'TENANT_ADMIN:%' AND r.scope_type='TENANT');

-- 挂载在租户系统配置目录，页面可见性和操作许可分别由统一门禁判断。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
VALUES(UUID_TO_BIN('019a65d0-0243-7000-8000-000000000004'),UUID_TO_BIN('019a65d0-0027-7000-8000-000000000004'),
 'MENU','builtin.navigation.configuration.scheduled-tasks','定时任务','Scheduled tasks','/configuration/scheduled-tasks',
 'configuration/scheduled-tasks','ri/timer-line','configuration.scheduledtask:read',20,'TENANT');
INSERT INTO platform_menu_resource(menu_id,resource_code)
VALUES(UUID_TO_BIN('019a65d0-0243-7000-8000-000000000004'),'configuration.scheduledtask');
