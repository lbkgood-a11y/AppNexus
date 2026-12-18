-- 法人组织类型及其本币。类型编码是稳定识别依据，租户修改类型名称不影响识别。
ALTER TABLE tenant_organization_unit
  ADD COLUMN local_currency CHAR(3) NULL COMMENT '法人组织本币币种，ISO 4217；仅 LEGAL_ENTITY 类型单元必填，其他类型为空';

-- 为每个已有租户补齐法人组织类型；按编码判重，已存在时跳过。
INSERT INTO tenant_organization_type (tenant_id, id, code, name)
SELECT tenant.id, UUID_TO_BIN(UUID()), 'LEGAL_ENTITY', '法人组织'
FROM platform_tenant tenant
WHERE NOT EXISTS (
    SELECT 1 FROM tenant_organization_type type
    WHERE type.tenant_id = tenant.id AND type.code = 'LEGAL_ENTITY');

-- 法人组织本币是保存和提交协议的前置条件；存量单元没有本币，由租户在维护页补充后生效。
