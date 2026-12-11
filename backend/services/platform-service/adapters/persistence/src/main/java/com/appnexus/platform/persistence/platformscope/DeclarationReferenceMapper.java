package com.appnexus.platform.persistence.platformscope;

import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.cursor.Cursor;

/** 组合应用启动核对所用的固定只读查询，由持久化门禁限制在无请求的只读事务内。 */
@Mapper
@PlatformScoped(tables={"business_object_encoder","business_object_configuration","access_role_data_policy",
    "access_role","access_permission","access_member_authorization","access_member_authorization_permission"})
public interface DeclarationReferenceMapper {
    /** @return 启用编码器的对象及编码字段，须在原事务内消费并关闭 */
    @Select("SELECT DISTINCT object_type, field_key FROM business_object_encoder WHERE enabled=TRUE")
    Cursor<Map<String, Object>> enabledCoding();

    /** @return 当前发布的绑定快照，须在原事务内消费并关闭 */
    @Select("SELECT object_type, CAST(published AS CHAR) AS snapshot FROM business_object_configuration WHERE published_version>0")
    Cursor<Map<String, Object>> publishedBindings();

    /** @return 启用角色的组合范围操作覆盖，须在原事务内消费并关闭 */
    @Select("SELECT dp.resource_type, p.code, CAST(dp.rules_json AS CHAR) AS rules FROM access_role_data_policy dp JOIN access_role r ON r.id=dp.role_id JOIN access_permission p ON p.id=dp.permission_id WHERE dp.scope_type='RULES' AND r.status='ENABLED' AND r.deleted_at IS NULL AND p.enabled=TRUE")
    Cursor<Map<String, Object>> roleOverrides();

    /** @return 有效自定义成员分支的组合范围操作覆盖，须在原事务内消费并关闭 */
    @Select("SELECT dp.resource_type, p.code, CAST(dp.rules_json AS CHAR) AS rules FROM access_member_authorization_permission dp JOIN access_member_authorization g ON g.tenant_id=dp.tenant_id AND g.member_id=dp.member_id AND g.role_id=dp.role_id JOIN access_role r ON r.id=g.role_id JOIN access_permission p ON p.id=dp.permission_id WHERE dp.scope_type='RULES' AND NOT g.inherit_data_scope AND (g.expires_at IS NULL OR g.expires_at>CURRENT_TIMESTAMP(6)) AND r.status='ENABLED' AND r.deleted_at IS NULL AND p.enabled=TRUE")
    Cursor<Map<String, Object>> memberOverrides();

    /** @return 启用角色保存的对象默认范围，须在原事务内消费并关闭 */
    @Select("SELECT CAST(object_scope_defaults AS CHAR) AS defaults_json FROM access_role WHERE status='ENABLED' AND deleted_at IS NULL AND object_scope_defaults IS NOT NULL")
    Cursor<Map<String, Object>> roleDefaults();

    /** @return 有效自定义成员分支保存的对象默认范围，须在原事务内消费并关闭 */
    @Select("SELECT CAST(g.object_scope_defaults AS CHAR) AS defaults_json FROM access_member_authorization g JOIN access_role r ON r.id=g.role_id WHERE NOT g.inherit_data_scope AND (g.expires_at IS NULL OR g.expires_at>CURRENT_TIMESTAMP(6)) AND r.status='ENABLED' AND r.deleted_at IS NULL AND g.object_scope_defaults IS NOT NULL")
    Cursor<Map<String, Object>> memberDefaults();
}
