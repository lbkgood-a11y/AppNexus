-- 核算组树及适用部门关系，按租户隔离并保证部门默认唯一。
CREATE TABLE md_accounting_group (
  id BINARY(16) NOT NULL COMMENT '核算组 UUID，服务端生成，创建后不变',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文，客户端不可指定',
  parent_id BINARY(16) NULL COMMENT '上级核算组 UUID，须为同租户核算组；NULL 表示根节点',
  depth TINYINT NOT NULL COMMENT '层级深度，根为 1，最大 6；由服务端按父节点计算，移动时同步更新子树',
  code VARCHAR(64) NOT NULL COMMENT '租户内唯一编码，1–64 个 ASCII 字母、数字、点、下划线或短横线，创建后不可修改',
  name VARCHAR(200) NOT NULL COMMENT '核算组名称，去除首尾空白后 1–200 字符，必填',
  organization_id BINARY(16) NOT NULL COMMENT '所属组织 UUID，数据权限依据；须为本租户启用组织且在操作范围内，不限组织类型',
  remarks VARCHAR(500) NOT NULL DEFAULT '' COMMENT '备注，最多 500 字符，缺省空',
  enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启用状态，缺省启用；停用仅阻止新引用，已有引用不受影响',
  version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，缺省 0，修改、移动、启停、部门关系变更各递增 1',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，来自可信认证主体；系统执行为 NULL',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间，数据库生成 UTC，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，与业务更新同事务写入',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '最后修改时间，数据库生成 UTC，微秒精度',
  PRIMARY KEY (id),
  UNIQUE KEY uk_md_accounting_group_tenant_row (tenant_id, id),
  UNIQUE KEY uk_md_accounting_group_tenant_code (tenant_id, code),
  KEY ix_md_accounting_group_tree (tenant_id, parent_id, code),
  KEY ix_md_accounting_group_tenant_status (tenant_id, enabled),
  KEY ix_md_accounting_group_organization (tenant_id, organization_id, id),
  CONSTRAINT fk_md_accounting_group_parent FOREIGN KEY (tenant_id, parent_id) REFERENCES md_accounting_group (tenant_id, id),
  CONSTRAINT fk_md_accounting_group_organization FOREIGN KEY (tenant_id, organization_id) REFERENCES tenant_organization_unit (tenant_id, id),
  CONSTRAINT ck_md_accounting_group_depth CHECK (depth BETWEEN 1 AND 6)
) COMMENT='核算组租户主数据档案，树形';

CREATE TABLE md_accounting_group_department (
  id BINARY(16) NOT NULL COMMENT '关系 UUID，服务端生成',
  tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID，取自可信租户上下文',
  accounting_group_id BINARY(16) NOT NULL COMMENT '核算组 UUID，须为同租户核算组',
  department_id BINARY(16) NOT NULL COMMENT '部门组织单元 UUID，须为同租户启用组织，不限组织类型',
  is_default BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否该部门的默认核算组；每个部门至多一个默认，供单据按部门带出',
  default_department_id BINARY(16) AS (IF(is_default, department_id, NULL)) STORED COMMENT '生成列：默认关系时等于部门 UUID，用于保证部门默认唯一，不可写入',
  created_by BINARY(16) NULL COMMENT '创建账号 UUID，来自可信认证主体',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间，数据库生成 UTC，微秒精度',
  updated_by BINARY(16) NULL COMMENT '最后修改账号 UUID，与关系变更同事务写入',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '最后修改时间，数据库生成 UTC，微秒精度',
  PRIMARY KEY (id),
  UNIQUE KEY uk_md_acct_group_dept (tenant_id, accounting_group_id, department_id),
  UNIQUE KEY uk_md_acct_group_dept_default (tenant_id, default_department_id),
  KEY ix_md_acct_group_dept_department (tenant_id, department_id),
  CONSTRAINT fk_md_acct_group_dept_group FOREIGN KEY (tenant_id, accounting_group_id) REFERENCES md_accounting_group (tenant_id, id),
  CONSTRAINT fk_md_acct_group_dept_department FOREIGN KEY (tenant_id, department_id) REFERENCES tenant_organization_unit (tenant_id, id)
) COMMENT='核算组适用部门关系，含部门默认核算组';

-- 登记核算组操作权限，角色和成员由统一授权模型配置。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES
 (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000001'),'TENANT','masterdata.accountinggroup:read','masterdata.accountinggroup','read','查看核算组','Read accounting groups','查询本租户授权范围内的核算组及其部门关系。'),
 (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000002'),'TENANT','masterdata.accountinggroup:create','masterdata.accountinggroup','create','新增核算组','Create accounting groups','在本租户授权组织范围内创建核算组。'),
 (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000003'),'TENANT','masterdata.accountinggroup:update','masterdata.accountinggroup','update','修改核算组','Update accounting groups','修改本租户授权范围内的核算组及其上级。'),
 (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000004'),'TENANT','masterdata.accountinggroup:set_status','masterdata.accountinggroup','set_status','启停核算组','Change accounting group status','启停本租户授权范围内的核算组。'),
 (UUID_TO_BIN('019a65d0-0258-7000-8000-000000000005'),'TENANT','masterdata.accountinggroup:assign_department','masterdata.accountinggroup','assign_department','维护核算组适用部门','Assign accounting group departments','维护本租户授权范围内的核算组与部门关系。');

-- 主数据下的入口排在仓库资料之后，读取权限由统一导航执行。
INSERT INTO platform_menu(id,parent_id,type,code,title_zh,title_en,route_path,component_key,icon,permission_code,sort_order,scope_type)
SELECT UUID_TO_BIN('019a65d0-0258-7000-8000-000000000006'),parent_id,'MENU','builtin.navigation.masterdata.accountinggroup',
       '核算组管理','Accounting groups','/master-data/accounting-group','master-data/accounting-group',
       'ri/calculator-line','masterdata.accountinggroup:read',sort_order+1,'TENANT'
FROM platform_menu
WHERE code='builtin.navigation.masterdata.warehouses' AND scope_type='TENANT';

INSERT INTO platform_menu_resource(menu_id,resource_code)
SELECT id,'masterdata.accountinggroup'
FROM platform_menu
WHERE code='builtin.navigation.masterdata.accountinggroup' AND scope_type='TENANT';

-- 按租户补齐组织分类，保留用户已配置的同码或同名类型。
INSERT INTO tenant_organization_type(tenant_id,id,code,name,created_by,updated_by)
SELECT tenant.id,UUID_TO_BIN(UUID()),'ACCOUNTING','核算组织',NULL,NULL
FROM platform_tenant tenant
WHERE NOT EXISTS (
  SELECT 1 FROM tenant_organization_type organization_type
  WHERE organization_type.tenant_id=tenant.id
    AND (organization_type.code='ACCOUNTING' OR organization_type.name='核算组织')
);
