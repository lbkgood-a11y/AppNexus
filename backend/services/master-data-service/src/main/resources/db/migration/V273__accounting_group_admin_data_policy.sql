-- 为既有租户系统管理员角色的核算组权限补齐 ALL 数据范围策略，避免存量升级库无法读取组织选项或列表。
INSERT INTO access_role_data_policy (
    tenant_id, role_id, permission_id, scope_type, resource_type,
    configured_by, configured_at, created_by, created_at, updated_by, updated_at
)
SELECT
    rp.tenant_id, rp.role_id, rp.permission_id, 'ALL', 'masterdata.accountinggroup',
    NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role_permission rp
JOIN access_role r ON r.tenant_id = rp.tenant_id AND r.id = rp.role_id
WHERE rp.permission_id IN (
    UUID_TO_BIN('019a65d0-0258-7000-8000-000000000001'),
    UUID_TO_BIN('019a65d0-0258-7000-8000-000000000002'),
    UUID_TO_BIN('019a65d0-0258-7000-8000-000000000003'),
    UUID_TO_BIN('019a65d0-0258-7000-8000-000000000004'),
    UUID_TO_BIN('019a65d0-0258-7000-8000-000000000005')
)
  AND r.scope_type = 'TENANT'
  AND r.code = 'sys_tenant_admin'
  AND r.role_type = 'SYSTEM'
  AND r.status = 'ENABLED'
  AND r.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1
    FROM access_role_data_policy existing
    WHERE existing.tenant_id = rp.tenant_id
      AND existing.role_id = rp.role_id
      AND existing.permission_id = rp.permission_id
  );

UPDATE access_role r
JOIN access_role_data_policy dp ON dp.tenant_id = r.tenant_id AND dp.role_id = r.id
    AND dp.resource_type = 'masterdata.accountinggroup'
SET r.version = r.version + 1, r.updated_by = NULL, r.updated_at = CURRENT_TIMESTAMP(6)
WHERE r.scope_type = 'TENANT' AND r.code = 'sys_tenant_admin' AND r.role_type = 'SYSTEM'
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL;

UPDATE tenant_member m
JOIN access_member_authorization member_role ON member_role.tenant_id = m.tenant_id AND member_role.member_id = m.id
JOIN access_role_data_policy dp ON dp.tenant_id = m.tenant_id AND dp.role_id = member_role.role_id
    AND dp.resource_type = 'masterdata.accountinggroup'
SET m.authority_version = m.authority_version + 1, m.updated_by = NULL, m.updated_at = CURRENT_TIMESTAMP(6)
WHERE member_role.inherit_data_scope
  AND (member_role.expires_at IS NULL OR member_role.expires_at > CURRENT_TIMESTAMP(6));
