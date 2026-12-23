package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.masterdata.organization.LegalEntityDirectory;
import com.appnexus.masterdata.organization.PersonnelDirectory;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectOrganizationChecks;
import java.util.UUID;

/** 通过组织与人员公开端口校验法人组织类型、部门可用性、人员归属并快照法人本币编码。 */
public final class MasterDataProjectOrganizationAdapter implements ProjectOrganizationChecks {
    private final LegalEntityDirectory organizations;
    private final PersonnelDirectory personnel;

    /**
     * @param organizations 法人组织目录公开端口
     * @param personnel 人员组织归属公开端口
     */
    public MasterDataProjectOrganizationAdapter(LegalEntityDirectory organizations,
                                                PersonnelDirectory personnel) {
        this.organizations = organizations;
        this.personnel = personnel;
    }

    /** {@inheritDoc} */
    @Override
    public String requireLegalEntityCurrency(VerifiedTenantContext context, UUID companyId,
                                             UUID departmentId, UUID staffId) {
        var company = organizations.organization(context, companyId);
        if (company == null || !company.enabled()) {
            throw new ProjectRejection(400, "PROJECT_LEGAL_ENTITY_REQUIRED", "companyId", "法人组织不可用或已停用");
        }
        if (!company.legalEntity()) {
            throw new ProjectRejection(400, "PROJECT_LEGAL_ENTITY_REQUIRED", "companyId", "所选组织不是法人组织类型");
        }
        if (company.localCurrency() == null || company.localCurrency().isBlank()) {
            throw new ProjectRejection(400, "PROJECT_LOCAL_CURRENCY_UNCONFIGURED", "companyId", "法人组织尚未配置本币");
        }
        var department = organizations.organization(context, departmentId);
        if (department == null || !department.enabled()) {
            throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", "departmentId", "业务部门不可用或已停用");
        }
        if (!personnel.personInOrganization(context.tenantId(), staffId, departmentId)) {
            throw new ProjectRejection(400, "PROJECT_REFERENCE_UNAVAILABLE", "staffId", "业务员不属于所选业务部门");
        }
        return company.localCurrency().trim().toUpperCase();
    }
}
