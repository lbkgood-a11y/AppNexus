package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;

/** 协议引用的批量资格校验端口。源对象权限不足、停用或角色不符一律视为不可用。 */
public interface AgreementReferenceChecks {
    /**
     * 商品与计量单位配对。
     *
     * @param productId 商品 UUID
     * @param unitId 计量单位 UUID
     */
    record ProductUnit(java.util.UUID productId, java.util.UUID unitId) {}

    /**
     * 校验一批引用在当前租户和当前主体的读取范围内仍然可用。
     *
     * @param context 可信租户成员
     * @param keys 去重后的引用键，单批最多 200 项，超出由实现分批
     * @throws com.appnexus.contracts.businessobject.BusinessObjects.Rejection 任一引用不可用时抛出
     */
    void requireAvailable(VerifiedTenantContext context, List<Key> keys);

    /**
     * 校验明细中商品与计量单位的归属及兼容关系。
     *
     * @param context 可信租户成员
     * @param units 明细中的商品与单位配对
     * @throws com.appnexus.contracts.businessobject.BusinessObjects.Rejection 单位与商品不兼容或未启用时抛出
     */
    default void requireCompatibleUnits(VerifiedTenantContext context, List<ProductUnit> units) {}

    /**
     * 校验协议所选核算组在当前租户与操作者范围内可用且适用当前部门。
     *
     * @param context 可信租户成员
     * @param accountingGroupId 核算组 UUID
     * @param departmentId 当前业务部门 UUID
     * @throws com.appnexus.contracts.businessobject.BusinessObjects.Rejection 核算组不可用或未关联当前部门时抛出
     */
    default void requireSelectableAccountingGroup(VerifiedTenantContext context,
                                                  java.util.UUID accountingGroupId,
                                                  java.util.UUID departmentId) {}
}
