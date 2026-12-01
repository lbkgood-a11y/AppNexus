-- 沿用统一平台审计读取权限，不新增授权或赋予额外数据范围。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
VALUES (UUID_TO_BIN('019a65d0-0233-7000-8000-000000000001'),UUID_TO_BIN('019a65d0-0027-7000-8000-000000000001'),
 'MENU','builtin.navigation.platform.audits','审计中心','Audit center','/platform/audits','platform/audits','ri/shield-check-line',
 'audit.entry:read',29,'PLATFORM');
