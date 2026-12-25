package com.appnexus.masterdata.adapter.persistence.masterdata;

import com.appnexus.masterdata.organization.PersonnelExecution;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.authorization.SubjectScopeFacts;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 主数据与组织领域实现的运行态主体范围事实适配器；
 * 为平台行权限执行器提供成员有效任职组织与组织归属启用仓库集合，保持模块边界内聚。
 */
@Component
public class MasterDataSubjectScopeFacts implements SubjectScopeFacts {
    private final PersonnelExecution personnel;
    private final SubjectScopeWarehouseMapper warehouses;
    private final ScopedWriteGate sqlGate;

    /**
     * @param personnel 人员任职公开端口，读取成员当前有效的任职组织
     * @param warehouses 启用仓库归属查询 Mapper
     * @param sqlGate 绑定受控服务只读查询到当前事务
     */
    public MasterDataSubjectScopeFacts(PersonnelExecution personnel,
                                       SubjectScopeWarehouseMapper warehouses,
                                       ScopedWriteGate sqlGate) {
        this.personnel = personnel;
        this.warehouses = warehouses;
        this.sqlGate = sqlGate;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> memberOrganizations(UUID tenantId, UUID memberId) {
        if (tenantId == null || memberId == null) return Set.of();
        var options = personnel.options(tenantId, memberId);
        if (options.isEmpty()) return Set.of();
        var orgs = new LinkedHashSet<UUID>();
        for (var option : options) {
            if (option.organizationId() != null && !option.organizationId().isBlank()) {
                orgs.add(UUID.fromString(option.organizationId()));
            }
        }
        return Set.copyOf(orgs);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> organizationWarehouses(UUID tenantId, Set<UUID> organizationIds) {
        if (tenantId == null || organizationIds == null || organizationIds.isEmpty()) return Set.of();
        sqlGate.authorizeServiceRead(tenantId, "access.scope:warehouses", List.of(tenantId.toString()), () -> true);
        var sorted = organizationIds.stream().filter(Objects::nonNull).map(UUID::toString).sorted().toList();
        var result = new LinkedHashSet<UUID>();
        for (int offset = 0; offset < sorted.size(); offset += 500) {
            var batch = sorted.subList(offset, Math.min(offset + 500, sorted.size()));
            for (String id : warehouses.enabledWarehousesByOrganizations(tenantId.toString(), batch)) {
                result.add(UUID.fromString(id));
            }
        }
        return Set.copyOf(result);
    }
}
