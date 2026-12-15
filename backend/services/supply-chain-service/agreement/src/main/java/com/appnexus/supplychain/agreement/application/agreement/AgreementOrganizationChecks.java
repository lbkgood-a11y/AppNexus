package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.UUID;

/** 协议归属组织的资格校验端口。跨租户、停用或不满足归属关系的组织一律视为不可用。 */
public interface AgreementOrganizationChecks {
    /**
     * 校验组织归属并返回本币快照。
     *
     * @param context 可信租户成员
     * @param companyId 法人组织标识
     * @param departmentId 业务部门标识
     * @param staffId 业务员人员档案标识
     * @return 启用的法人组织本币 ISO 4217
     * @throws com.appnexus.contracts.businessobject.BusinessObjects.Rejection 组织不可用、不是法人组织或未配置本币时抛出
     */
    String requireLegalEntityCurrency(VerifiedTenantContext context, UUID companyId,
                                      UUID departmentId, UUID staffId);
}
