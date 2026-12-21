package com.appnexus.masterdata.adapter.persistence.organization;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 核算组占用组织删除保护查询；沿用组织删除写入许可，在组织删除事务内阻止删除仍被核算组引用的组织。
 */
@Mapper
@PlatformScoped(tables = {"md_accounting_group", "md_accounting_group_department"})
interface AccountingGroupDeletionGuardMapper {
    /**
     * 检查目标组织是否仍被核算组归属或适用部门关系引用。
     *
     * @param tenant 可信租户 UUID
     * @param organization 已校验删除权限的组织 UUID
     * @return 被核算组或适用部门引用时返回 true
     */
    @GuardedScope(tenant = "tenant", recordId = "organization", resource = "organization.unit", actions = "delete")
    @Select("SELECT EXISTS(SELECT 1 FROM md_accounting_group WHERE tenant_id=UUID_TO_BIN(#{tenant})"
            + " AND organization_id=UUID_TO_BIN(#{organization})) OR EXISTS(SELECT 1 FROM md_accounting_group_department"
            + " WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND department_id=UUID_TO_BIN(#{organization}))")
    boolean organizationReferencedByAccountingGroup(@Param("tenant") String tenant,
                                                    @Param("organization") String organization);
}
