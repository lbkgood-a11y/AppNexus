package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.UUID;

/** 组织、人员归属与法人本币快照输出端口。 */
public interface ProjectOrganizationChecks {
    /**
     * 校验所选法人组织已启用且类型为 LEGAL_ENTITY、业务部门已启用且业务员归属该部门，
     * 并返回法人组织配置的本币 ISO 4217 编码。
     *
     * @param context 可信租户成员
     * @param companyId 法人组织 UUID
     * @param departmentId 业务部门 UUID
     * @param staffId 业务员 UUID
     * @return 3 位大写本币编码
     */
    String requireLegalEntityCurrency(VerifiedTenantContext context, UUID companyId,
                                      UUID departmentId, UUID staffId);
}
