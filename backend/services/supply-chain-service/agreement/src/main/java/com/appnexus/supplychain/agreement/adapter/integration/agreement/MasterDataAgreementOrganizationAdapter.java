package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import com.appnexus.masterdata.organization.LegalEntityDirectory;
import com.appnexus.masterdata.organization.PersonnelDirectory;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementOrganizationChecks;
import java.util.UUID;

/**
 * 通过组织与人员公开端口校验协议归属。法人组织按不可变类型编码识别，
 * 本币取该组织自身配置；部门与业务员关系按人员当前有效归属判断。
 */
public final class MasterDataAgreementOrganizationAdapter implements AgreementOrganizationChecks {
    private final LegalEntityDirectory organizations;
    private final PersonnelDirectory personnel;

    /** @param organizations 组织归属公开端口 @param personnel 人员组织归属公开端口 */
    public MasterDataAgreementOrganizationAdapter(LegalEntityDirectory organizations,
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
            throw new AgreementRejection(400, "AGREEMENT_LEGAL_ENTITY_REQUIRED", "companyId",
                    "法人组织不可用或已停用");
        }
        if (!company.legalEntity()) {
            throw new AgreementRejection(400, "AGREEMENT_LEGAL_ENTITY_REQUIRED", "companyId",
                    "所选组织不是法人组织类型");
        }
        if (company.localCurrency() == null || company.localCurrency().isBlank()) {
            throw new AgreementRejection(400, "AGREEMENT_LOCAL_CURRENCY_UNCONFIGURED", "companyId",
                    "法人组织尚未配置本币");
        }
        var department = organizations.organization(context, departmentId);
        if (department == null || !department.enabled()) {
            throw new AgreementRejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE", "departmentId",
                    "业务部门不可用或已停用");
        }
        if (!personnel.personInOrganization(context.tenantId(), staffId, departmentId)) {
            throw new AgreementRejection(400, "AGREEMENT_REFERENCE_UNAVAILABLE", "staffId",
                    "业务员不属于所选业务部门");
        }
        return company.localCurrency();
    }
}
