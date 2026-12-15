-- 平台目录按对象查询全部授权并按租户排序。保留原租户优先唯一键，供租户准入点查使用。
CREATE INDEX ix_object_grant_type_tenant ON business_object_tenant_grant (object_type, tenant_id);
