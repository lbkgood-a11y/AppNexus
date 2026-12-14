package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences.*;
import java.util.UUID;

/** 已生效协议引用的受控查询端口，仅由协议持久化适配器实现。 */
public interface AgreementReferenceQueries {
    /** @param plan 权威引用计划 @param query 业务侧和有效性条件 @return 授权页和总数 */
    Page effective(AccessPlan plan, ReferenceQuery query);

    /**
     * 在同一数据视图内读取协议与当前版本明细。
     * @param plan 权威引用计划
     * @param agreementId 目标协议
     * @param expectedRevisionNo 选择时的版本
     * @param lineKey 可选明细键
     * @param query 与选择一致的业务条件
     * @return 可用协议和当前侧明细
     */
    Selection require(AccessPlan plan, UUID agreementId, int expectedRevisionNo, UUID lineKey, ReferenceQuery query);
}
