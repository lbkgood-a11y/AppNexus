package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;

/** 字典值校验输出端口（复用平台 supply_trade_type 等字典）。 */
public interface ProjectDictionaryChecks {
    /**
     * 校验字典编码值已启用。
     *
     * @param context 可信租户成员
     * @param dictionaryCode 字典编码（如 {@code supply_trade_type}）
     * @param value 待校验值，为空时跳过
     * @param field 字段名称，用于错误定位
     */
    void requireEnabled(VerifiedTenantContext context, String dictionaryCode, String value, String field);
}
