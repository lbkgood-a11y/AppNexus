-- 租户用户组 / 部门批量授权表与实时生效权限视图扩展
-- 所有自有表均以 id 为单列主键，并具备 created_by、created_at、updated_by、updated_at 四个标准审计字段。

CREATE TABLE access_subject_group (
    id BINARY(16) NOT NULL COMMENT '用户组唯一标识 UUID，服务端生成',
    tenant_id BINARY(16) NOT NULL COMMENT '所属可信租户 UUID',
    code VARCHAR(64) NOT NULL COMMENT '用户组稳定编码，同租户唯一',
    name VARCHAR(128) NOT NULL COMMENT '用户组展示名称',
    description VARCHAR(500) NULL COMMENT '用户组用途说明，可空',
    organization_id BINARY(16) NULL COMMENT '可选关联的本租户组织单元 UUID，用于按部门归类批量授权',
    enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用：1 启用参与权限继承，0 停用不再生效',
    version BIGINT NOT NULL DEFAULT 1 COMMENT '乐观锁版本号，每次修改递增',
    created_by BINARY(16) NULL COMMENT '记录创建账号 UUID，来自可信认证上下文，系统执行或历史未知时为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录创建时间，由数据库按 UTC 生成，精确到微秒',
    updated_by BINARY(16) NULL COMMENT '记录最后修改账号 UUID，来自可信认证上下文，系统执行或历史未知时为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '记录最后修改时间，由数据库按 UTC 生成，精确到微秒',
    PRIMARY KEY (id),
    UNIQUE KEY uk_access_subject_group_tenant_code (tenant_id, code),
    UNIQUE KEY uk_access_subject_group_tenant_id (tenant_id, id),
    KEY idx_access_subject_group_tenant_org (tenant_id, organization_id),
    CONSTRAINT fk_access_subject_group_tenant FOREIGN KEY (tenant_id) REFERENCES platform_tenant (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户用户组（支持按组/部门批量授角色，组停用时实时失效）';

CREATE TABLE access_subject_group_member (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录自增主键',
    tenant_id BINARY(16) NOT NULL COMMENT '所属可信租户 UUID',
    group_id BINARY(16) NOT NULL COMMENT '所属用户组 UUID',
    member_id BINARY(16) NOT NULL COMMENT '组内租户成员 UUID',
    created_by BINARY(16) NULL COMMENT '记录创建账号 UUID，来自可信认证上下文',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录创建时间，UTC，精确到微秒',
    updated_by BINARY(16) NULL COMMENT '记录最后修改账号 UUID，来自可信认证上下文',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '记录最后修改时间，UTC，精确到微秒',
    PRIMARY KEY (id),
    UNIQUE KEY uk_access_subject_group_member (tenant_id, group_id, member_id),
    KEY idx_access_subject_group_member_lookup (tenant_id, member_id, group_id),
    CONSTRAINT fk_access_subject_group_member_group FOREIGN KEY (tenant_id, group_id) REFERENCES access_subject_group (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_access_subject_group_member_member FOREIGN KEY (tenant_id, member_id) REFERENCES tenant_member (tenant_id, id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户用户组与成员关联关系';

CREATE TABLE access_subject_group_role (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录自增主键',
    tenant_id BINARY(16) NOT NULL COMMENT '所属可信租户 UUID',
    group_id BINARY(16) NOT NULL COMMENT '所属用户组 UUID',
    role_id BINARY(16) NOT NULL COMMENT '授予该用户组的租户角色 UUID',
    created_by BINARY(16) NULL COMMENT '记录创建账号 UUID，来自可信认证上下文',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录创建时间，UTC，精确到微秒',
    updated_by BINARY(16) NULL COMMENT '记录最后修改账号 UUID，来自可信认证上下文',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '记录最后修改时间，UTC，精确到微秒',
    PRIMARY KEY (id),
    UNIQUE KEY uk_access_subject_group_role (tenant_id, group_id, role_id),
    KEY idx_access_subject_group_role_lookup (tenant_id, role_id, group_id),
    CONSTRAINT fk_access_subject_group_role_group FOREIGN KEY (tenant_id, group_id) REFERENCES access_subject_group (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_access_subject_group_role_role FOREIGN KEY (role_id) REFERENCES access_role (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户用户组与角色批量授权关系';

-- 扩展统一有效租户权限视图：合并“直接分配给成员的角色”与“启用用户组批量授予的角色”。
CREATE OR REPLACE VIEW access_effective_tenant_permission AS
SELECT DISTINCT mr.tenant_id, mr.member_id, m.account_id, p.code permission_code
FROM access_member_role mr
JOIN tenant_member m ON m.tenant_id = mr.tenant_id AND m.id = mr.member_id
JOIN identity_account a ON a.id = m.account_id
JOIN platform_tenant t ON t.id = m.tenant_id
JOIN access_role r ON r.id = mr.role_id AND r.tenant_id = mr.tenant_id
JOIN access_role_permission rp ON rp.role_id = r.id
JOIN access_permission p ON p.id = rp.permission_id
JOIN access_member_authorization g ON g.tenant_id = mr.tenant_id AND g.member_id = mr.member_id AND g.role_id = mr.role_id
WHERE m.enabled = TRUE AND m.removed_at IS NULL AND a.enabled = TRUE AND t.enabled = TRUE
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL AND p.enabled = TRUE
  AND (g.expires_at IS NULL OR g.expires_at > CURRENT_TIMESTAMP(6))
UNION
SELECT DISTINCT gm.tenant_id, gm.member_id, m.account_id, p.code permission_code
FROM access_subject_group grp
JOIN access_subject_group_member gm ON gm.tenant_id = grp.tenant_id AND gm.group_id = grp.id
JOIN access_subject_group_role gr ON gr.tenant_id = grp.tenant_id AND gr.group_id = grp.id
JOIN tenant_member m ON m.tenant_id = gm.tenant_id AND m.id = gm.member_id
JOIN identity_account a ON a.id = m.account_id
JOIN platform_tenant t ON t.id = m.tenant_id
JOIN access_role r ON r.id = gr.role_id AND r.tenant_id = grp.tenant_id
JOIN access_role_permission rp ON rp.role_id = r.id
JOIN access_permission p ON p.id = rp.permission_id
WHERE grp.enabled = TRUE
  AND m.enabled = TRUE AND m.removed_at IS NULL AND a.enabled = TRUE AND t.enabled = TRUE
  AND r.status = 'ENABLED' AND r.deleted_at IS NULL AND p.enabled = TRUE;
