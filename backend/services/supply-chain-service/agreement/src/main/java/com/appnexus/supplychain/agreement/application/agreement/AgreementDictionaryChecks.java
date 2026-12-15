package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.Collection;

/**
 * 协议字典值校验端口。提交审批时复核修订中保存的字典值仍属于对应字典的启用项，
 * 保存草稿时不校验，以便草稿可以暂存未完成的内容。
 */
public interface AgreementDictionaryChecks {
    /**
     * @param context 安全边界验证的租户成员
     * @param dictionaryCode 固定字典编码
     * @param values 修订中保存的业务值；空集合表示本修订未使用该字典
     * @throws com.appnexus.supplychain.agreement.api.agreement.AgreementRejection 字典不存在或任一业务值不是启用项
     */
    void requireEnabled(VerifiedTenantContext context, String dictionaryCode, Collection<String> values);
}
