package com.appnexus.platform.persistence.configuration;

import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.persistence.mybatis.GuardedScope;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 平台目录固定 SQL；新增同事务写入租户投影，租户扩展不进入平台管理结果。 */
@Mapper
@PlatformScoped(tables={"platform_dictionary", "platform_dictionary_item", "platform_tenant", "tenant_dictionary", "tenant_dictionary_item", "platform_dictionary_status_history"})
public interface PlatformDictionaryMapper {
    /** 平台字典查询行，时间由数据库以 UTC 提供。 */
    record DictionaryRow(String id, String code, String name, String description, String status,
                         int sortOrder, long version, Instant updatedAt) {}

    /** 基础项查询行，业务值按字符串读取。 */
    record ItemRow(String id, String dictionaryId, String parentId, String code, String value,
                   String name, String description, String status, int sortOrder, long version,
                   Instant updatedAt) {}

    /** @return 平台共享字典目录 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read")
    @Select("""
        SELECT BIN_TO_UUID(id), code, name, description, status, sort_order, version, updated_at
        FROM platform_dictionary WHERE #{actor} IS NOT NULL ORDER BY sort_order, code
        """)
    List<DictionaryRow> dictionaries(@Param("actor") String actor);

    /** @param dictionaryId 平台字典 UUID @return 指定共享字典的基础项 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read")
    @Select("""
        SELECT BIN_TO_UUID(id), BIN_TO_UUID(dictionary_id), BIN_TO_UUID(parent_id),
               code, item_value, name, description, status, sort_order, version, updated_at
        FROM platform_dictionary_item WHERE #{actor} IS NOT NULL AND dictionary_id=UUID_TO_BIN(#{dictionaryId})
        ORDER BY sort_order, code
        """)
    List<ItemRow> items(@Param("actor") String actor, @Param("dictionaryId") String dictionaryId);
    /** 只在匹配聚合、项标识和并发版本时更新默认名称与可信审计。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformUpdate=true,
        platformWritePermissions={"platform.dictionary:item_update"})
    @Update("""
        UPDATE platform_dictionary_item
        SET name=#{name}, version=version+1, updated_by=UUID_TO_BIN(#{actor}), updated_at=CURRENT_TIMESTAMP(6)
        WHERE dictionary_id=UUID_TO_BIN(#{dictionaryId}) AND id=UUID_TO_BIN(#{itemId}) AND version=#{version}
        """)
    int renameItem(@Param("actor") String actor, @Param("dictionaryId") String dictionaryId,
                   @Param("itemId") String itemId, @Param("name") String name, @Param("version") long version);

    /** 同事务更新继承名称的活动关联项；租户覆盖及历史停用状态由原记录持有。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformUpdate=true,
        platformWritePermissions={"platform.dictionary:item_update"})
    @Update("""
        UPDATE tenant_dictionary_item
        SET name=#{name}, version=version+1, updated_by=UUID_TO_BIN(#{actor}), updated_at=CURRENT_TIMESTAMP(6)
        WHERE platform_item_id=UUID_TO_BIN(#{itemId}) AND platform_name_override IS NULL
          AND deleted_at IS NULL AND CAST(name AS BINARY) <> CAST(#{name} AS BINARY)
        """)
    int renameInheritedItems(@Param("actor") String actor, @Param("itemId") String itemId, @Param("name") String name);
    /** 共享目录发布与租户开通共用同一数据库锁顺序。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read")
    @Select("SELECT BIN_TO_UUID(id) FROM platform_dictionary WHERE #{actor} IS NOT NULL ORDER BY id FOR UPDATE")
    List<String> lockSharedCatalog(@Param("actor") String actor);

    /** 插入平台字典；编码冲突与相关投影在同事务回滚。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:create"})
    @Insert("""
        INSERT INTO platform_dictionary(id,code,name,description,sort_order,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{id}),#{code},#{name},#{description},#{sortOrder},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    int createDictionary(@Param("actor") String actor, @Param("id") String id, @Param("code") String code,
                         @Param("name") String name, @Param("description") String description, @Param("sortOrder") int sortOrder);

    /** 为已有租户建立容器；任何同编码租户记录触发唯一约束并回滚平台创建。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:create"})
    @Insert("""
        INSERT INTO tenant_dictionary(id,tenant_id,code,name,description,status,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(UUID()),t.id,d.code,d.name,d.description,d.status,d.sort_order,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        FROM platform_tenant t CROSS JOIN platform_dictionary d
        WHERE d.id=UUID_TO_BIN(#{id})
        """)
    int projectDictionary(@Param("actor") String actor, @Param("id") String id);

    /** 字典须启用，非空上级须属于同一字典；追加只允许引用已存在的节点。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:item_create"})
    @Insert("""
        INSERT INTO platform_dictionary_item(id,dictionary_id,parent_id,code,item_value,name,description,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(#{id}),d.id,parent.id,#{code},#{value},#{name},#{description},#{sortOrder},
          UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        FROM platform_dictionary d
        LEFT JOIN platform_dictionary_item parent ON parent.dictionary_id=d.id AND parent.id=UUID_TO_BIN(#{parentId})
        WHERE d.id=UUID_TO_BIN(#{dictionaryId}) AND d.status='ENABLED'
          AND (#{parentId} IS NULL OR parent.id IS NOT NULL)
        """)
    int createItem(@Param("actor") String actor, @Param("dictionaryId") String dictionaryId, @Param("id") String id,
                   @Param("parentId") String parentId, @Param("code") String code, @Param("value") String value, @Param("name") String name,
                   @Param("description") String description, @Param("sortOrder") int sortOrder);

    /** 为当前共享字典补齐旧租户缺失的容器；已删除字典仍占用编码，不恢复。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:item_create"})
    @Insert("""
        INSERT INTO tenant_dictionary(id,tenant_id,code,name,description,status,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(UUID()),t.id,d.code,d.name,d.description,d.status,d.sort_order,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        FROM platform_tenant t CROSS JOIN platform_dictionary d
        WHERE d.id=UUID_TO_BIN(#{dictionaryId}) AND NOT EXISTS(
          SELECT 1 FROM tenant_dictionary existing WHERE existing.tenant_id=t.id AND existing.code=d.code)
        """)
    int ensureTenantContainers(@Param("actor") String actor, @Param("dictionaryId") String dictionaryId);

    /** 同租户历史、扩展项的唯一键仍有效；任一租户冲突均回滚整个目录发布。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:item_create"})
    @Insert("""
        INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,parent_id,platform_item_id,code,item_value,name,description,
          status,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(UUID()),d.tenant_id,d.id,parent.id,i.id,i.code,i.item_value,i.name,i.description,
          i.status,i.sort_order,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor})
        FROM platform_dictionary_item i JOIN platform_dictionary p ON p.id=i.dictionary_id
        JOIN tenant_dictionary d ON d.code=p.code AND d.deleted_at IS NULL
        LEFT JOIN tenant_dictionary_item parent ON parent.tenant_id=d.tenant_id AND parent.dictionary_id=d.id
          AND parent.platform_item_id=i.parent_id AND parent.deleted_at IS NULL
        WHERE i.id=UUID_TO_BIN(#{id}) AND (i.parent_id IS NULL OR parent.id IS NOT NULL)
        """)
    int projectItem(@Param("actor") String actor, @Param("id") String id);
    /** 状态写入前锁定同编码的租户字典，与业务引用登记的父锁一致。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:set_status")
    @Select("""
        SELECT BIN_TO_UUID(t.id) FROM tenant_dictionary t JOIN platform_dictionary d ON d.code=t.code
        WHERE d.id=UUID_TO_BIN(#{dictionaryId}) AND #{actor} IS NOT NULL AND t.deleted_at IS NULL
        ORDER BY t.id FOR UPDATE OF t
        """)
    List<String> lockTenantDictionaries(@Param("actor") String actor, @Param("dictionaryId") String dictionaryId);

    /** 状态与版本原子更新，普通编辑和重复启停不会写入成功历史。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformUpdate=true,
        platformWritePermissions={"platform.dictionary:set_status"})
    @Update("""
        UPDATE platform_dictionary
        SET status=#{status},version=version+1,updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6)
        WHERE id=UUID_TO_BIN(#{dictionaryId}) AND version=#{version} AND status<>#{status}
        """)
    int setDictionaryStatus(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,
                            @Param("status") String status,@Param("version") long version);

    /** 指定父字典和基础项的乐观更新，拒绝跨字典目标。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformUpdate=true,
        platformWritePermissions={"platform.dictionary:set_status"})
    @Update("""
        UPDATE platform_dictionary_item
        SET status=#{status},version=version+1,updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6)
        WHERE dictionary_id=UUID_TO_BIN(#{dictionaryId}) AND id=UUID_TO_BIN(#{itemId})
          AND version=#{version} AND status<>#{status}
        """)
    int setItemStatus(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,
                      @Param("itemId") String itemId,@Param("status") String status,@Param("version") long version);

    /** 只同步关联基础项的有效状态，租户扩展和名称覆盖不参与更新。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformUpdate=true,
        platformWritePermissions={"platform.dictionary:set_status"})
    @Update("""
        UPDATE tenant_dictionary_item t
        JOIN platform_dictionary_item i ON i.id=t.platform_item_id
        JOIN platform_dictionary d ON d.id=i.dictionary_id
        SET t.status=IF(d.status='ENABLED',i.status,'DISABLED'),t.version=t.version+1,
            t.updated_by=UUID_TO_BIN(#{actor}),t.updated_at=CURRENT_TIMESTAMP(6)
        WHERE d.id=UUID_TO_BIN(#{dictionaryId}) AND (#{itemId} IS NULL OR i.id=UUID_TO_BIN(#{itemId}))
          AND t.deleted_at IS NULL AND t.status<>IF(d.status='ENABLED',i.status,'DISABLED')
        """)
    int projectStatus(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,
                      @Param("itemId") String itemId);

    /** 成功状态变化的不可变历史，实际更新和插入同事务。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read", platformInsert=true,
        platformWritePermissions={"platform.dictionary:set_status"})
    @Insert("""
        INSERT INTO platform_dictionary_status_history
        (id,dictionary_id,item_id,old_status,new_status,result_version,created_by,updated_by)
        VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(#{dictionaryId}),UUID_TO_BIN(#{itemId}),#{before},#{after},
          #{version},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    int appendStatus(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,@Param("itemId") String itemId,
                     @Param("before") String before,@Param("after") String after,@Param("version") long version);

    /** 查询行的状态为变更发生时的原值，时间为 UTC。 */
    record HistoryRow(String before, String after, String actor, Instant at, long version) {}

    /** 分页读取共享字典或基础项历史。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read")
    @Select("""
        SELECT old_status,new_status,BIN_TO_UUID(created_by),created_at,result_version
        FROM platform_dictionary_status_history
        WHERE #{actor} IS NOT NULL AND dictionary_id=UUID_TO_BIN(#{dictionaryId}) AND item_id <=> UUID_TO_BIN(#{itemId})
        ORDER BY created_at DESC,id DESC LIMIT #{size} OFFSET #{offset}
        """)
    List<HistoryRow> history(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,
        @Param("itemId") String itemId,@Param("offset") long offset,@Param("size") int size);

    /** 统计和列表使用相同对象及平台权限。 */
    @GuardedScope(platformActor="actor", platformPermission="platform.dictionary:read")
    @Select("""
        SELECT COUNT(*) FROM platform_dictionary_status_history
        WHERE #{actor} IS NOT NULL AND dictionary_id=UUID_TO_BIN(#{dictionaryId}) AND item_id <=> UUID_TO_BIN(#{itemId})
        """)
    long historyCount(@Param("actor") String actor,@Param("dictionaryId") String dictionaryId,@Param("itemId") String itemId);
}
