package com.appnexus.supplychain.agreement.adapter.integration.agreement;

import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.*;
import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.application.agreement.AgreementNames;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 通过主数据已有授权批量端口补齐客商、商品及单位名称。 */
public final class MasterDataAgreementNames implements AgreementNames {
    private static final List<Field> FIELDS = List.of(
            new Field("counterpartyId", "counterpartyName", PARTNER),
            new Field("supplierId", "supplierName", PARTNER),
            new Field("customerId", "customerName", PARTNER),
            new Field("commissionPartyId", "commissionPartyName", PARTNER),
            new Field("productId", "productName", PRODUCT),
            new Field("unitId", "unitName", PRODUCT_UNIT));
    private final MasterDataReferenceNames source;

    /** @param source 主数据授权批量端口，源表继续由主数据拥有 */
    public MasterDataAgreementNames(MasterDataReferenceNames source) {
        this.source = source;
    }

    /** {@inheritDoc} */
    @Override
    public List<Map<String, Object>> resolve(VerifiedTenantContext context, List<Map<String, Object>> rows) {
        var keys = rows.stream().flatMap(row -> FIELDS.stream().flatMap(field -> field.key(row).stream()))
                .distinct().toList();
        if (keys.isEmpty()) return rows;
        var known = ReferenceNames.resolveKeys(source, context, keys);
        return rows.stream().<Map<String, Object>>map(row -> {
            var enriched = new LinkedHashMap<>(row);
            FIELDS.forEach(field -> field.key(row).map(known::get)
                    .ifPresent(value -> enriched.put(field.name(), value)));
            return enriched;
        }).toList();
    }

    private record Field(String id, String name, String type) {
        private Optional<Key> key(Map<String, Object> row) {
            return row.get(id) instanceof String value ? Optional.of(new Key(type, value)) : Optional.empty();
        }
    }
}
