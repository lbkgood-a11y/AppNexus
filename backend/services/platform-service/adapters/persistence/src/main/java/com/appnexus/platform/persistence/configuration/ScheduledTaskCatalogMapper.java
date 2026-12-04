package com.appnexus.platform.persistence.configuration;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement.Draft;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 平台目录及其开放关系固定 SQL，由统一平台权限门禁限制操作者。 */
@Mapper
@PlatformScoped(tables={"scheduled_task_catalog","scheduled_task_catalog_tenant","platform_tenant"})
interface ScheduledTaskCatalogMapper extends com.appnexus.contracts.businessobject.BusinessObjects.DataAccessExecutor {
    /** @return 平台权限门禁实际控制的目录资源 */
    @Override
    default java.util.Set<String> enforcedResources() {
        return java.util.Set.of("platform.scheduledcatalog");
    }
    String COLUMNS = "BIN_TO_UUID(id) id,code,name_zh nameZh,name_en nameEn,target_key targetKey,enabled,revision";

    /** 平台目录持久化投影。 */
    record CatalogPo(String id, String code, String nameZh, String nameEn, String targetKey, boolean enabled, long revision) {}

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read")
    @Select("SELECT " + COLUMNS + " FROM scheduled_task_catalog WHERE UUID_TO_BIN(#{actor}) IS NOT NULL ORDER BY code LIMIT 50 OFFSET #{offset}")
    List<CatalogPo> list(@Param("actor") String actor, @Param("offset") int offset);

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read")
    @Select("SELECT " + COLUMNS + " FROM scheduled_task_catalog WHERE id=UUID_TO_BIN(#{id}) AND UUID_TO_BIN(#{actor}) IS NOT NULL")
    CatalogPo find(@Param("actor") String actor, @Param("id") String id);

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read")
    @Select("""
        SELECT BIN_TO_UUID(tenant_id) FROM scheduled_task_catalog_tenant
        WHERE catalog_id=UUID_TO_BIN(#{id}) AND enabled=TRUE AND UUID_TO_BIN(#{actor}) IS NOT NULL
        ORDER BY tenant_id
        """)
    List<String> openTenants(@Param("actor") String actor, @Param("id") String id);

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read",platformInsert=true,
        platformWritePermissions={"platform.scheduledcatalog:manage"})
    @Insert("""
        INSERT INTO scheduled_task_catalog(id,code,name_zh,name_en,target_key,target_version,default_parameters,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{id}),#{draft.code},#{draft.nameZh},#{draft.nameEn},#{draft.targetKey},1,JSON_OBJECT(),
            UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    int insert(@Param("actor") String actor, @Param("id") String id, @Param("draft") Draft draft);

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read",platformUpdate=true,
        platformWritePermissions={"platform.scheduledcatalog:manage"})
    @Update("""
        UPDATE scheduled_task_catalog SET enabled=#{enabled},revision=revision+1,
            updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6)
        WHERE id=UUID_TO_BIN(#{id}) AND revision=#{revision}
        """)
    int update(@Param("actor") String actor, @Param("id") String id, @Param("revision") long revision,
               @Param("enabled") boolean enabled);

    @GuardedScope(platformActor="actor",platformPermission="platform.scheduledcatalog:read",platformInsert=true,
        platformWritePermissions={"platform.scheduledcatalog:manage"})
    @Insert("""
        INSERT INTO scheduled_task_catalog_tenant(id,catalog_id,tenant_id,enabled,created_by,updated_by)
        SELECT UUID_TO_BIN(#{binding}),UUID_TO_BIN(#{id}),t.id,#{open},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        FROM platform_tenant t WHERE t.id=UUID_TO_BIN(#{tenant}) AND (#{open}=FALSE OR t.enabled=TRUE)
        ON DUPLICATE KEY UPDATE enabled=#{open}, updated_by=UUID_TO_BIN(#{actor}), updated_at=CURRENT_TIMESTAMP(6)
        """)
    int setTenantOpen(@Param("actor") String actor, @Param("id") String id, @Param("tenant") String tenant,
                      @Param("binding") String binding, @Param("open") boolean open);
}
