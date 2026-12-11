-- 保留历史质检、计量待办及租户唯一键，仅扩充收货准备类型。
ALTER TABLE bw_inbound_preparation
  DROP CHECK chk_preparation_kind,
  MODIFY kind VARCHAR(16) NOT NULL COMMENT 'QUALITY 待质检、METER 待计量、RECEIPT 待收货准备',
  ADD CONSTRAINT chk_preparation_kind_v2 CHECK (kind IN ('QUALITY','METER','RECEIPT'));

-- 仅登记可显式授予的派单权限，不能代替打开草稿、收货或过账。
INSERT INTO access_permission(id,scope_type,code,resource,action,name_zh,name_en,description)
VALUES(UUID_TO_BIN('019a65d0-0257-7000-8000-000000000001'),'TENANT','warehousing.receipt:prepare',
'warehousing.receipt','prepare','生成收货准备待办','Prepare receipt','仅生成待办，不开单、不扣减通知额度、不写库存');

-- 仅允许授权主体在自身租户内执行，不新增角色或成员授权。
INSERT INTO access_permission_scope_type(permission_id,scope_type,resource_type)
SELECT id,'ALL',resource FROM access_permission WHERE scope_type='TENANT' AND code='warehousing.receipt:prepare';
