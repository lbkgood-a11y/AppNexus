package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;
import java.util.Map;

/** 主数据展示名称批量回填端口。 */
public interface ProjectNames {
    /**
     * 为项目列表或修订头/明细回填客商、商品、单位、核算组等授权展示名称。
     *
     * @param context 可信租户成员
     * @param rows 待回填行集合
     * @param keyMappings 目标名称字段名到源 ID 字段名与引用类型的映射，由适配器解释
     */
    void enrich(VerifiedTenantContext context, List<Map<String, Object>> rows, Map<String, String> keyMappings);
}
