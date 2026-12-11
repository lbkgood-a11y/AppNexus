package com.appnexus.platform.persistence.businessobject.configuration;

import com.appnexus.platform.authorization.FieldCatalog;
import com.appnexus.platform.authorization.FieldSecurity;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** 把租户字段登记投影到统一授权中心，不读取原单或创建独立授权表。 */
@Component
public final class TenantExtensionFieldCatalog implements FieldCatalog.Extensions {
    private final ConfigurationMapper mapper;
    /** @param mapper 仅消费角色管理事务授予的租户级读取许可 */
    public TenantExtensionFieldCatalog(ConfigurationMapper mapper){this.mapper=mapper;}

    /** {@inheritDoc} */
    @Override public List<FieldSecurity.Descriptor> fields(UUID tenant){
        return mapper.fieldMetadata(tenant.toString()).stream().map(row->{
            String type=(String)row.get("objectType");
            String key=(String)row.get("fieldKey");
            String name=type+" · "+row.get("label");
            return new FieldSecurity.Descriptor("extension."+type,key,name,name,FieldSecurity.Kind.TEXT,
                List.of(FieldSecurity.Mode.READ_ONLY,FieldSecurity.Mode.MASKED,FieldSecurity.Mode.HIDDEN));
        }).toList();
    }
}
