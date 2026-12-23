package com.appnexus.supplychain.project.application.project;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;
import java.util.UUID;

/** 主数据与核算组引用校验输出端口。 */
public interface ProjectReferenceChecks {
    /** 商品与计量单位配对。 */
    record ProductUnit(UUID productId, UUID unitId) {
    }

    /** 校验所有引用键存在且在调用者授权范围内。 */
    void requireAvailable(VerifiedTenantContext context, List<Key> keys);

    /** 校验所有商品与交易/标准计量单位兼容且已启用。 */
    void requireCompatibleUnits(VerifiedTenantContext context, List<ProductUnit> units);

    /** 校验可选核算组可用且关联到指定业务部门。 */
    void requireSelectableAccountingGroup(VerifiedTenantContext context, UUID accountingGroupId, UUID departmentId);
}
