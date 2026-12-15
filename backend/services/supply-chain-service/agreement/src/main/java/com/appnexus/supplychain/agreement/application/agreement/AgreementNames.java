package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;
import java.util.Map;

/** 对已授权的协议行批量回填名称。源对象权限不足时不返回名称。 */
public interface AgreementNames {
    /** @param context 可信租户成员 @param rows 已完成协议范围和字段保护的行 @return 同序的业务行和可见名称 */
    List<Map<String, Object>> resolve(VerifiedTenantContext context, List<Map<String, Object>> rows);
}
