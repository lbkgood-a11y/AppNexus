-- 协议提交审批、变更和终止使用独立权限；查询、草稿写入、删除和引用权限不因此扩大。
-- 放弃变更与提交变更审批同属变更语义，与发起变更共用权限码，仍为独立操作标识。
INSERT INTO access_permission (id, scope_type, code, resource, action, name_zh, name_en, description)
VALUES
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'), 'TENANT',
     'supplychain.agreement:submit', 'supplychain.agreement', 'submit', '提交供应链协议审批',
     'Submit supply chain agreement for approval', '在授权租户和记录范围内提交协议新建审批'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'), 'TENANT',
     'supplychain.agreement:change', 'supplychain.agreement', 'change', '变更供应链协议',
     'Change supply chain agreement', '在授权租户和记录范围内发起变更、放弃变更或提交变更审批'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'), 'TENANT',
     'supplychain.agreement:terminate', 'supplychain.agreement', 'terminate', '终止供应链协议',
     'Terminate supply chain agreement', '在授权租户和记录范围内提交协议终止审批');

INSERT INTO access_permission_scope_type (permission_id, scope_type, resource_type)
VALUES
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'), 'ALL', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'), 'RULES', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'), 'ALL', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'), 'RULES', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'), 'ALL', 'supplychain.agreement'),
    (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'), 'RULES', 'supplychain.agreement');

-- 仅给仍拥有组织授权管理能力的既有租户系统管理员补入新增权限。
-- 已定制成员授权快照、普通角色和已撤权角色均不扩大。
INSERT INTO access_role_permission (tenant_id, role_id, permission_id, scope_type, granted_by, granted_at,
    created_by, created_at, updated_by, updated_at)
SELECT r.tenant_id, r.id, p.id, 'TENANT',
    rp.granted_by, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
JOIN access_permission granted ON granted.id = rp.permission_id
    AND granted.code = 'organization.permission:grant' AND granted.enabled
JOIN access_permission p ON p.id IN (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'),
    UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'),
    UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'))
WHERE r.scope_type = 'TENANT' AND r.code = 'sys_tenant_admin' AND r.role_type = 'SYSTEM'
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL;

INSERT INTO access_role_data_policy (tenant_id, role_id, permission_id, scope_type, resource_type,
    configured_by, configured_at, created_by, created_at, updated_by, updated_at)
SELECT tenant_id, role_id, permission_id, 'ALL', 'supplychain.agreement',
    NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role_permission
WHERE permission_id IN (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'),
    UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'),
    UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'));

UPDATE access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
    AND rp.permission_id IN (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'),
        UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'),
        UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'))
SET r.version = r.version + 1, r.updated_by = NULL, r.updated_at = CURRENT_TIMESTAMP(6);

UPDATE tenant_member m
JOIN access_member_authorization member_role ON member_role.tenant_id = m.tenant_id AND member_role.member_id = m.id
JOIN access_role_permission rp ON rp.tenant_id = m.tenant_id AND rp.role_id = member_role.role_id
    AND rp.permission_id IN (UUID_TO_BIN('019a65d0-0267-7000-8000-000000000001'),
        UUID_TO_BIN('019a65d0-0267-7000-8000-000000000002'),
        UUID_TO_BIN('019a65d0-0267-7000-8000-000000000003'))
SET m.authority_version = m.authority_version + 1, m.updated_by = NULL, m.updated_at = CURRENT_TIMESTAMP(6)
WHERE member_role.inherit_data_scope
  AND (member_role.expires_at IS NULL OR member_role.expires_at > CURRENT_TIMESTAMP(6));
