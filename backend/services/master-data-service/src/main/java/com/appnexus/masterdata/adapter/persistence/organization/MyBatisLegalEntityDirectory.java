package com.appnexus.masterdata.adapter.persistence.organization;

import com.appnexus.masterdata.organization.LegalEntityDirectory;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * 组织归属公开查询适配器。租户只取自调用方传入的可信上下文，
 * 跨租户组织一律视为不存在，不返回类型、启停或本币等归属事实。
 *
 * <p>调用方必须在已授权的业务事务内先取得本次组织标识的只读许可，
 * 本适配器不再重复判断业务功能权限。</p>
 */
@Repository
public class MyBatisLegalEntityDirectory implements LegalEntityDirectory {
    private final OrganizationDomainMapper mapper;
    private final ScopedWriteGate gate;

    /** @param mapper 组织领域固定存储映射 @param gate 事务范围许可 */
    public MyBatisLegalEntityDirectory(OrganizationDomainMapper mapper, ScopedWriteGate gate) {
        this.mapper = mapper;
        this.gate = gate;
    }

    /** {@inheritDoc} */
    @Override
    public Organization organization(VerifiedTenantContext context, UUID organizationId) {
        if (context == null || organizationId == null) {
            return null;
        }
        byte[] tenant = ByteBuffer.allocate(16)
                .putLong(context.tenantId().getMostSignificantBits())
                .putLong(context.tenantId().getLeastSignificantBits()).array();
        String id = organizationId.toString();
        gate.authorizeServiceRead(context.tenantId(), "organization.unit:read-attributes", List.of(id), () -> true);
        return mapper.organization(tenant, id).stream()
                .findFirst().<Organization>map(row -> new Organization(organizationId, flag(row, "enabled"),
                        text(row, "typeCode"), text(row, "localCurrency")))
                .orElse(null);
    }

    private static boolean flag(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return Boolean.TRUE.equals(value) || (value instanceof Number number && number.intValue() != 0);
    }

    private static String text(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
