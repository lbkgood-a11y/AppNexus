package com.appnexus.masterdata.adapter.integration.accountinggroup;

import com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.OrganizationOption;
import com.appnexus.masterdata.application.accountinggroup.DepartmentDirectory;
import com.appnexus.masterdata.organization.LegalEntityDirectory;
import com.appnexus.masterdata.organization.OrganizationStructure;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 通过公开的组织与法人目录端口向核算组用例提供组织存在性、启停状态及授权范围内的组织列表。
 */
public final class OrganizationDepartmentAdapter implements DepartmentDirectory {
    private final OrganizationStructure organizations;
    private final LegalEntityDirectory legalEntities;
    private final TransactionTemplate readTransaction;

    /**
     * @param organizations 组织结构公开端口（支持按租户上下文批量读取可见组织）
     * @param legalEntities 组织归属目录（用于可信启停校验）
     * @param transactionManager 同数据源事务管理器（保证读取组织属性时存在活跃事务同步）
     */
    public OrganizationDepartmentAdapter(OrganizationStructure organizations,
                                         LegalEntityDirectory legalEntities,
                                         PlatformTransactionManager transactionManager) {
        this.organizations = Objects.requireNonNull(organizations);
        this.legalEntities = Objects.requireNonNull(legalEntities);
        this.readTransaction = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.readTransaction.setReadOnly(true);
    }

    /** {@inheritDoc} */
    @Override
    public boolean isOrganizationEnabled(VerifiedTenantContext context, UUID organizationId) {
        return Boolean.TRUE.equals(readTransaction.execute(status -> {
            var org = legalEntities.organization(context, organizationId);
            return org != null && org.enabled();
        }));
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, OrgInfo> readableOrganizations(VerifiedTenantContext context, Collection<UUID> organizationIds) {
        if (organizationIds == null || organizationIds.isEmpty()) {
            return Map.of();
        }
        var result = new LinkedHashMap<UUID, OrgInfo>();
        for (var unit : organizations.units(context, organizationIds)) {
            result.put(unit.id(), new OrgInfo(unit.id(), unit.code(), unit.name(), unit.enabled()));
        }
        return Map.copyOf(result);
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, OrgInfo> displayOrganizations(VerifiedTenantContext context, Collection<UUID> organizationIds) {
        if (organizationIds == null || organizationIds.isEmpty()) {
            return Map.of();
        }
        try {
            return readableOrganizations(context, organizationIds);
        } catch (SecurityException denied) {
            return Map.of();
        }
    }

    /** {@inheritDoc} */
    @Override
    public List<OrganizationOption> listEnabledOrganizations(VerifiedTenantContext context) {
        try {
            return organizations.units().stream()
                    .filter(OrganizationStructure.Unit::enabled)
                    .map(u -> new OrganizationOption(
                            u.id().toString(),
                            u.code(),
                            u.name(),
                            u.parentId() == null ? null : u.parentId().toString(),
                            u.enabled()))
                    .toList();
        } catch (SecurityException denied) {
            return List.of();
        }
    }
}
