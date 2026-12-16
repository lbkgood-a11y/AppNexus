package com.appnexus.masterdata.organization;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.UUID;

/**
 * 组织归属公开查询端口。业务模块据此确认组织类型、启停状态与法人组织本币。
 * 本端口只返回组织的公开归属属性，不返回人员、岗位或任职关系。
 */
public interface LegalEntityDirectory {
    /** 法人组织类型的稳定识别编码；租户修改类型名称不影响识别。 */
    String LEGAL_ENTITY_TYPE = "LEGAL_ENTITY";

    /**
     * 组织归属快照。
     *
     * @param organizationId 组织标识
     * @param enabled 组织是否启用；停用组织不可被新业务单据选择
     * @param typeCode 组织类型编码，创建后不可改
     * @param localCurrency 法人组织本币 ISO 4217；非法人组织为空
     */
    record Organization(UUID organizationId, boolean enabled, String typeCode, String localCurrency) {
        /** @return 是否属于法人组织类型 */
        public boolean legalEntity() {
            return LEGAL_ENTITY_TYPE.equals(typeCode);
        }
    }

    /**
     * 读取同租户组织的类型、启停状态与本币快照。
     *
     * @param context 可信租户成员
     * @param organizationId 目标组织标识
     * @return 组织不存在时为 null；跨租户组织一律视为不存在
     */
    Organization organization(VerifiedTenantContext context, UUID organizationId);
}
