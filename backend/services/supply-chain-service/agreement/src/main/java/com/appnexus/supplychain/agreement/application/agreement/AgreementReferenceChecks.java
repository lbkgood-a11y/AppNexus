package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;

/** 协议引用的批量资格校验端口。源对象权限不足、停用或角色不符一律视为不可用。 */
public interface AgreementReferenceChecks {
    /**
     * 校验一批引用在当前租户和当前主体的读取范围内仍然可用。
     *
     * @param context 可信租户成员
     * @param keys 去重后的引用键，单批最多 200 项，超出由实现分批
     * @throws com.appnexus.contracts.businessobject.BusinessObjects.Rejection 任一引用不可用时抛出
     */
    void requireAvailable(VerifiedTenantContext context, List<Key> keys);
}
