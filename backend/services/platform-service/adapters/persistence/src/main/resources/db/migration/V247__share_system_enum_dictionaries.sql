-- 以 V19 的稳定编码和业务值补齐共享目录，保留存量租户的标识、自定义名称和停用状态。
START TRANSACTION;
INSERT INTO platform_dictionary(id,code,name,sort_order)
VALUES
    (UUID_TO_BIN(UUID()),'common_status','通用状态',10),
    (UUID_TO_BIN(UUID()),'menu_type','菜单类型',20),
    (UUID_TO_BIN(UUID()),'role_scope_type','角色管理域',30),
    (UUID_TO_BIN(UUID()),'role_type','角色类型',40),
    (UUID_TO_BIN(UUID()),'organization_relation_type','组织关系类型',50),
    (UUID_TO_BIN(UUID()),'organization_capability','组织操作能力',60)
ON DUPLICATE KEY UPDATE id=platform_dictionary.id;

INSERT INTO platform_dictionary_item(id,dictionary_id,code,item_value,name,sort_order)
SELECT UUID_TO_BIN(UUID()),d.id,v.code,v.item_value,v.name,v.sort_order
FROM platform_dictionary d JOIN (
    SELECT 'common_status' AS dictionary_code,'enabled' AS code,'ENABLED' AS item_value,'启用' AS name,10 AS sort_order
    UNION ALL SELECT 'common_status' AS dictionary_code,'disabled' AS code,'DISABLED' AS item_value,'停用' AS name,20 AS sort_order
    UNION ALL SELECT 'menu_type' AS dictionary_code,'directory' AS code,'DIRECTORY' AS item_value,'目录' AS name,10 AS sort_order
    UNION ALL SELECT 'menu_type' AS dictionary_code,'menu' AS code,'MENU' AS item_value,'菜单' AS name,20 AS sort_order
    UNION ALL SELECT 'menu_type' AS dictionary_code,'button' AS code,'BUTTON' AS item_value,'按钮' AS name,30 AS sort_order
    UNION ALL SELECT 'role_scope_type' AS dictionary_code,'platform' AS code,'PLATFORM' AS item_value,'平台' AS name,10 AS sort_order
    UNION ALL SELECT 'role_scope_type' AS dictionary_code,'tenant' AS code,'TENANT' AS item_value,'租户' AS name,20 AS sort_order
    UNION ALL SELECT 'role_type' AS dictionary_code,'system' AS code,'SYSTEM' AS item_value,'系统角色' AS name,10 AS sort_order
    UNION ALL SELECT 'role_type' AS dictionary_code,'custom' AS code,'CUSTOM' AS item_value,'自定义角色' AS name,20 AS sort_order
    UNION ALL SELECT 'organization_relation_type' AS dictionary_code,'business_ownership' AS code,'BUSINESS_OWNERSHIP' AS item_value,'业务归属' AS name,10 AS sort_order
    UNION ALL SELECT 'organization_relation_type' AS dictionary_code,'financial_ownership' AS code,'FINANCIAL_OWNERSHIP' AS item_value,'财务归属' AS name,20 AS sort_order
    UNION ALL SELECT 'organization_capability' AS dictionary_code,'read' AS code,'READ' AS item_value,'查看' AS name,10 AS sort_order
    UNION ALL SELECT 'organization_capability' AS dictionary_code,'create' AS code,'CREATE' AS item_value,'创建' AS name,20 AS sort_order
    UNION ALL SELECT 'organization_capability' AS dictionary_code,'update' AS code,'UPDATE' AS item_value,'修改' AS name,30 AS sort_order
    UNION ALL SELECT 'organization_capability' AS dictionary_code,'delete' AS code,'DELETE' AS item_value,'删除' AS name,40 AS sort_order
    UNION ALL SELECT 'organization_capability' AS dictionary_code,'grant' AS code,'GRANT' AS item_value,'授权管理' AS name,50 AS sort_order
) v ON d.code=v.dictionary_code
WHERE NOT EXISTS (SELECT 1 FROM platform_dictionary_item i
    WHERE i.dictionary_id=d.id AND (i.code=v.code OR i.item_value=v.item_value));

INSERT INTO tenant_dictionary(id,tenant_id,code,name,description,status,sort_order)
SELECT UUID_TO_BIN(UUID()),t.id,p.code,p.name,p.description,'ENABLED',p.sort_order
FROM platform_tenant t CROSS JOIN platform_dictionary p
WHERE p.code IN ('common_status','menu_type','role_scope_type','role_type','organization_relation_type','organization_capability')
  AND NOT EXISTS (SELECT 1 FROM tenant_dictionary d WHERE d.tenant_id=t.id AND d.code=p.code);

UPDATE tenant_dictionary d JOIN platform_dictionary p ON d.code=p.code
JOIN tenant_dictionary_item i ON i.dictionary_id=d.id AND i.tenant_id=d.tenant_id
JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id AND pi.code=i.code AND BINARY pi.item_value=BINARY i.item_value
SET i.platform_item_id=pi.id,
    i.platform_name_override=IF(BINARY i.name<>BINARY pi.name,i.name,NULL),
    i.updated_at=i.updated_at
WHERE p.code IN ('common_status','menu_type','role_scope_type','role_type','organization_relation_type','organization_capability')
  AND d.deleted_at IS NULL AND i.deleted_at IS NULL AND i.parent_id IS NULL AND i.platform_item_id IS NULL;

INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,platform_item_id,code,item_value,name,description,status,sort_order)
SELECT UUID_TO_BIN(UUID()),d.tenant_id,d.id,i.id,i.code,i.item_value,i.name,i.description,
       IF(p.status='ENABLED',i.status,'DISABLED'),i.sort_order
FROM platform_dictionary p JOIN platform_dictionary_item i ON i.dictionary_id=p.id AND i.parent_id IS NULL
JOIN tenant_dictionary d ON d.code=p.code AND d.deleted_at IS NULL
WHERE p.code IN ('common_status','menu_type','role_scope_type','role_type','organization_relation_type','organization_capability')
  AND NOT EXISTS (SELECT 1 FROM tenant_dictionary_item existing
      WHERE existing.tenant_id=d.tenant_id AND existing.dictionary_id=d.id
        AND (existing.code=i.code OR existing.item_value=i.item_value));
COMMIT;
