-- 新增协议管理读取权限。现有范围解析继续由统一授权执行。
INSERT INTO access_permission (id, scope_type, code, resource, action, name_zh, name_en, description)
VALUES (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001'), 'TENANT',
    'supplychain.agreement:list', 'supplychain.agreement', 'list', '查询供应链协议',
    'Read supply chain agreements', '在授权租户和记录范围内查询协议、版本及审批历史');

INSERT INTO access_permission_scope_type (permission_id, scope_type, resource_type)
VALUES
    (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001'), 'ALL', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001'), 'RULES', 'supplychain.agreement');

-- 三个管理菜单共用一个权限和一个管理组件；类型由固定路由设置，记录范围由后端校验。
INSERT INTO platform_menu (id, parent_id, type, code, title_zh, title_en, icon, sort_order, scope_type)
VALUES (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000010'), NULL, 'DIRECTORY',
    'builtin.navigation.supply-chain', '供应链管理', 'Supply chain', 'ri/folder-line', 45, 'TENANT');

INSERT INTO platform_menu (id, parent_id, type, code, title_zh, title_en, route_path,
    component_key, icon, permission_code, sort_order, scope_type)
VALUES
    (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000011'), UUID_TO_BIN('019a65d0-0263-7000-8000-000000000010'),
    'MENU', 'builtin.navigation.supply-chain.purchase-agreements', '采购协议', 'Purchase agreements',
    '/supply-chain/purchase-agreements', 'supply-chain/purchase-agreements', 'ri/file-list-line', 'supplychain.agreement:list', 1, 'TENANT'),
    (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000012'), UUID_TO_BIN('019a65d0-0263-7000-8000-000000000010'),
    'MENU', 'builtin.navigation.supply-chain.sales-agreements', '销售协议', 'Sales agreements',
    '/supply-chain/sales-agreements', 'supply-chain/sales-agreements', 'ri/file-list-line', 'supplychain.agreement:list', 2, 'TENANT'),
    (UUID_TO_BIN('019a65d0-0263-7000-8000-000000000013'), UUID_TO_BIN('019a65d0-0263-7000-8000-000000000010'),
    'MENU', 'builtin.navigation.supply-chain.tripartite-agreements', '三方协议', 'Tripartite agreements',
    '/supply-chain/tripartite-agreements', 'supply-chain/tripartite-agreements', 'ri/file-list-line', 'supplychain.agreement:list', 3, 'TENANT');

-- 仅给仍拥有组织授权管理能力的既有租户系统管理员补入新增读权限。
-- 已定制成员授权快照、普通角色和已撤权角色均不扩大。
INSERT INTO access_role_permission (tenant_id, role_id, permission_id, scope_type, granted_by, granted_at,
    created_by, created_at, updated_by, updated_at)
SELECT r.tenant_id, r.id, UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001'), 'TENANT',
    rp.granted_by, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
JOIN access_permission p ON p.id = rp.permission_id AND p.code = 'organization.permission:grant' AND p.enabled
WHERE r.scope_type = 'TENANT' AND r.code = 'sys_tenant_admin' AND r.role_type = 'SYSTEM'
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL;

INSERT INTO access_role_data_policy (tenant_id, role_id, permission_id, scope_type, resource_type,
    configured_by, configured_at, created_by, created_at, updated_by, updated_at)
SELECT tenant_id, role_id, permission_id, 'ALL', 'supplychain.agreement',
    NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role_permission
WHERE permission_id = UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001');

UPDATE access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
    AND rp.permission_id = UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001')
SET r.version = r.version + 1, r.updated_by = NULL, r.updated_at = CURRENT_TIMESTAMP(6);

UPDATE tenant_member m
JOIN access_member_authorization member_role ON member_role.tenant_id = m.tenant_id AND member_role.member_id = m.id
JOIN access_role_permission rp ON rp.tenant_id = m.tenant_id AND rp.role_id = member_role.role_id
    AND rp.permission_id = UUID_TO_BIN('019a65d0-0263-7000-8000-000000000001')
SET m.authority_version = m.authority_version + 1, m.updated_by = NULL, m.updated_at = CURRENT_TIMESTAMP(6)
WHERE member_role.inherit_data_scope
  AND (member_role.expires_at IS NULL OR member_role.expires_at > CURRENT_TIMESTAMP(6));
