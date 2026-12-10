-- 仅登记到场事件权限和可配置范围，不向租户、角色或成员授予权限。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES(UUID_TO_BIN('019a65d0-0256-7000-8000-000000000001'),'TENANT','warehousing.inboundquality:prepare',
'warehousing.inboundquality','prepare','生成待质检任务','Prepare quality task','仅生成待办，不含采样登记'),
(UUID_TO_BIN('019a65d0-0256-7000-8000-000000000002'),'TENANT','warehousing.inboundmetering:prepare',
'warehousing.inboundmetering','prepare','生成待计量任务','Prepare metering task','仅生成待办，不含计量登记');

-- 与现有入仓目标资源一致，仅允许显式配置租户内全范围。
INSERT INTO access_permission_scope_type(permission_id,scope_type,resource_type)
SELECT id,'ALL',resource FROM access_permission WHERE scope_type='TENANT'
AND code IN ('warehousing.inboundquality:prepare','warehousing.inboundmetering:prepare');