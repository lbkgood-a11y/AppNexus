-- 平台字典入口复用共享字典读取权限，由统一导航模型控制可见性。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
VALUES (UUID_TO_BIN('019a65d0-0239-7000-8000-000000000001'),UUID_TO_BIN('019a65d0-0027-7000-8000-000000000001'),
 'MENU','builtin.navigation.platform.dictionaries','业务字典','Business dictionaries','/platform/dictionaries',
 'platform/dictionaries','ri/book-2-line','platform.dictionary:read',30,'PLATFORM');
-- 授权管理工作台通过显式资源关联管理只读和基础项改名权限。
INSERT INTO platform_menu_resource(menu_id,resource_code)
VALUES (UUID_TO_BIN('019a65d0-0239-7000-8000-000000000001'),'platform.dictionary');
