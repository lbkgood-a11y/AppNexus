-- 新增供应链业务项目（TradeProject）全部租户权限、数据范围支持及双菜单入口（以销定购 / 以购定销）。
-- 两个菜单共享同一业务对象与权限集合；通过平台目录 builtin.navigation.supply-chain.projects 挂载在供应链管理下。
-- 系统迁移无账号上下文，审计账号列为 NULL，时间由数据库按 UTC 生成。

INSERT INTO access_permission (id, scope_type, code, resource, action, name_zh, name_en, description)
VALUES
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'), 'TENANT',
     'supplychain.project:list', 'supplychain.project', 'list', '查询业务项目',
     'Read trade projects', '在授权租户和记录范围内查询业务项目、修订版本及审批历史'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'), 'TENANT',
     'supplychain.project:create', 'supplychain.project', 'create', '新建业务项目',
     'Create trade project', '在授权租户和记录范围内新建业务项目草稿'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'), 'TENANT',
     'supplychain.project:update', 'supplychain.project', 'update', '编辑业务项目',
     'Update trade project', '在授权租户和记录范围内保存业务项目草稿或复制采购明细到销售'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'), 'TENANT',
     'supplychain.project:delete', 'supplychain.project', 'delete', '删除业务项目草稿',
     'Delete trade project draft', '在授权租户和记录范围内删除从未生效的项目草稿'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'), 'TENANT',
     'supplychain.project:submit', 'supplychain.project', 'submit', '提交业务项目审批',
     'Submit trade project for approval', '在授权租户和记录范围内提交项目新建审批'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'), 'TENANT',
     'supplychain.project:change', 'supplychain.project', 'change', '变更业务项目',
     'Change trade project', '在授权租户和记录范围内发起变更、放弃变更或提交变更审批'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'), 'TENANT',
     'supplychain.project:terminate', 'supplychain.project', 'terminate', '终止业务项目',
     'Terminate trade project', '在授权租户和记录范围内提交项目终止审批'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'), 'TENANT',
     'supplychain.project:complete', 'supplychain.project', 'complete', '完结或重开业务项目',
     'Complete or reopen trade project', '在授权租户和记录范围内完结已生效项目或重开已完结项目'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'), 'TENANT',
     'supplychain.project:reference', 'supplychain.project', 'reference', '引用已生效业务项目',
     'Reference effective trade projects', '供下游采购/销售合同查询及复核已生效业务项目');

INSERT INTO access_permission_scope_type (permission_id, scope_type, resource_type)
VALUES
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'), 'RULES', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'), 'ALL', 'supplychain.project'),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'), 'RULES', 'supplychain.project');

-- 在“供应链管理”下新增“项目管理”二级目录及两个业务菜单，目录本身不绑定权限码。
INSERT INTO platform_menu (
    id, parent_id, type, code, title_zh, title_en, icon, sort_order, scope_type,
    created_by, created_at, updated_by, updated_at
)
SELECT
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000020'),
    id,
    'DIRECTORY',
    'builtin.navigation.supply-chain.projects',
    '项目管理',
    'Project management',
    'ri/folder-line',
    0,
    'TENANT',
    NULL,
    CURRENT_TIMESTAMP(6),
    NULL,
    CURRENT_TIMESTAMP(6)
FROM platform_menu
WHERE code = 'builtin.navigation.supply-chain'
  AND type = 'DIRECTORY'
  AND scope_type = 'TENANT';

INSERT INTO platform_menu (
    id, parent_id, type, code, title_zh, title_en, route_path,
    component_key, icon, permission_code, sort_order, scope_type,
    created_by, created_at, updated_by, updated_at
)
VALUES
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000021'),
     UUID_TO_BIN('019a65d0-0275-7000-8000-000000000020'),
     'MENU', 'builtin.navigation.supply-chain.projects-sale-for-buy', '以销定购项目', 'Sale-for-buy projects',
     '/supply-chain/projects-sale-for-buy', 'supply-chain/projects-sale-for-buy', 'ri/briefcase-line',
     'supplychain.project:list', 1, 'TENANT',
     NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)),
    (UUID_TO_BIN('019a65d0-0275-7000-8000-000000000022'),
     UUID_TO_BIN('019a65d0-0275-7000-8000-000000000020'),
     'MENU', 'builtin.navigation.supply-chain.projects-buy-for-sale', '以购定销项目', 'Buy-for-sale projects',
     '/supply-chain/projects-buy-for-sale', 'supply-chain/projects-buy-for-sale', 'ri/briefcase-line',
     'supplychain.project:list', 2, 'TENANT',
     NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6));

-- 仅给仍拥有组织授权管理能力的既有租户系统管理员补入新增权限，普通角色与定制快照不扩大。
INSERT INTO access_role_permission (tenant_id, role_id, permission_id, scope_type, granted_by, granted_at,
    created_by, created_at, updated_by, updated_at)
SELECT r.tenant_id, r.id, p.id, 'TENANT',
    rp.granted_by, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
JOIN access_permission granted ON granted.id = rp.permission_id
    AND granted.code = 'organization.permission:grant' AND granted.enabled
JOIN access_permission p ON p.id IN (
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'))
WHERE r.scope_type = 'TENANT' AND r.code = 'sys_tenant_admin' AND r.role_type = 'SYSTEM'
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL;

INSERT INTO access_role_data_policy (tenant_id, role_id, permission_id, scope_type, resource_type,
    configured_by, configured_at, created_by, created_at, updated_by, updated_at)
SELECT tenant_id, role_id, permission_id, 'ALL', 'supplychain.project',
    NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6), NULL, CURRENT_TIMESTAMP(6)
FROM access_role_permission
WHERE permission_id IN (
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'),
    UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'));

UPDATE access_role r
JOIN access_role_permission rp ON rp.tenant_id = r.tenant_id AND rp.role_id = r.id
    AND rp.permission_id IN (
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'))
SET r.version = r.version + 1, r.updated_by = NULL, r.updated_at = CURRENT_TIMESTAMP(6);

UPDATE tenant_member m
JOIN access_member_authorization member_role ON member_role.tenant_id = m.tenant_id AND member_role.member_id = m.id
JOIN access_role_permission rp ON rp.tenant_id = m.tenant_id AND rp.role_id = member_role.role_id
    AND rp.permission_id IN (
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000001'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000002'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000003'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000004'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000005'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000006'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000007'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000008'),
        UUID_TO_BIN('019a65d0-0275-7000-8000-000000000009'))
SET m.authority_version = m.authority_version + 1, m.updated_by = NULL, m.updated_at = CURRENT_TIMESTAMP(6)
WHERE member_role.inherit_data_scope
  AND (member_role.expires_at IS NULL OR member_role.expires_at > CURRENT_TIMESTAMP(6));
