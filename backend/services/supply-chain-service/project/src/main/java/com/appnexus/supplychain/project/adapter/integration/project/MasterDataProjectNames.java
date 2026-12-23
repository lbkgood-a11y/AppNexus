package com.appnexus.supplychain.project.adapter.integration.project;

import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.application.project.ProjectNames;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 通过主数据批量授权端口回填项目头与明细的客商、商品与计量单位名称。 */
public final class MasterDataProjectNames implements ProjectNames {
    private final MasterDataReferenceNames source;

    /** @param source 主数据批量引用端口 */
    public MasterDataProjectNames(MasterDataReferenceNames source) {
        this.source = source;
    }

    /** {@inheritDoc} */
    @Override
    public void enrich(VerifiedTenantContext context, List<Map<String, Object>> rows, Map<String, String> keyMappings) {
        if (rows == null || rows.isEmpty() || keyMappings == null || keyMappings.isEmpty()) {
            return;
        }
        Set<Key> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            for (String spec : keyMappings.values()) {
                int split = spec.indexOf(':');
                String type = spec.substring(0, split);
                String idField = spec.substring(split + 1);
                if (row.get(idField) instanceof String id && !id.isBlank()) {
                    keys.add(new Key(type, id));
                }
            }
        }
        if (keys.isEmpty()) {
            return;
        }
        Map<Key, String> resolved = ReferenceNames.resolveKeys(source, context, new ArrayList<>(keys));
        for (Map<String, Object> row : rows) {
            for (Map.Entry<String, String> entry : keyMappings.entrySet()) {
                String spec = entry.getValue();
                int split = spec.indexOf(':');
                String type = spec.substring(0, split);
                String idField = spec.substring(split + 1);
                if (row.get(idField) instanceof String id && !id.isBlank()) {
                    String name = resolved.get(new Key(type, id));
                    if (name != null) {
                        row.put(entry.getKey(), name);
                    }
                }
            }
        }
    }
}
