-- 为核算组权限补充统一数据范围类型，确保租户管理员初始化和规则作用域派生一致。
INSERT IGNORE INTO access_permission_scope_type (permission_id, scope_type, resource_type)
VALUES
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000001'), 'ALL', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000001'), 'RULES', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000002'), 'ALL', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000002'), 'RULES', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000003'), 'ALL', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000003'), 'RULES', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000004'), 'ALL', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000004'), 'RULES', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000005'), 'ALL', 'masterdata.accountinggroup'),
    (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000005'), 'RULES', 'masterdata.accountinggroup');
