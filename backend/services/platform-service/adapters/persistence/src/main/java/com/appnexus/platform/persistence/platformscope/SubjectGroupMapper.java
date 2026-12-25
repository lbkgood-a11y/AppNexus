package com.appnexus.platform.persistence.platformscope;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

/**
 * 租户用户组批量授权持久化 Mapper；全部语句受 GuardedScope 与事务级 ScopedWriteGate 约束，
 * 严格限定当前可信租户，不跨租户读取或修改关系。
 */
@Mapper
@PlatformScoped(tables = {
    "access_subject_group", "access_subject_group_member", "access_subject_group_role",
    "tenant_member", "access_role", "tenant_organization_unit",
    "access_authorization_audit", "access_effective_tenant_permission",
    "platform_administrator", "identity_account"
})
public interface SubjectGroupMapper {
    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:read", serviceKeys = {"tenant"}, serviceRead = true)
    @Select({
        "<script>",
        "SELECT COUNT(*) FROM access_subject_group g WHERE g.tenant_id=UUID_TO_BIN(#{tenant})",
        "<if test='pattern != null'>AND (g.code LIKE #{pattern} ESCAPE '\\\\' OR g.name LIKE #{pattern} ESCAPE '\\\\')</if>",
        "<if test='enabled != null'>AND g.enabled=#{enabled}</if>",
        "</script>"
    })
    long count(@Param("tenant") String tenant, @Param("pattern") String pattern, @Param("enabled") Boolean enabled);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:read", serviceKeys = {"tenant"}, serviceRead = true)
    @Select({
        "<script>",
        "SELECT BIN_TO_UUID(g.id) id,g.code,g.name,g.description,BIN_TO_UUID(g.organization_id) organization_id,g.enabled,g.version,g.updated_at,",
        "(SELECT COUNT(*) FROM access_subject_group_member gm JOIN tenant_member m ON m.tenant_id=gm.tenant_id AND m.id=gm.member_id WHERE gm.tenant_id=g.tenant_id AND gm.group_id=g.id AND m.removed_at IS NULL) member_count,",
        "(SELECT COUNT(*) FROM access_subject_group_role gr JOIN access_role r ON r.id=gr.role_id WHERE gr.tenant_id=g.tenant_id AND gr.group_id=g.id AND r.deleted_at IS NULL) role_count",
        "FROM access_subject_group g WHERE g.tenant_id=UUID_TO_BIN(#{tenant})",
        "<if test='pattern != null'>AND (g.code LIKE #{pattern} ESCAPE '\\\\' OR g.name LIKE #{pattern} ESCAPE '\\\\')</if>",
        "<if test='enabled != null'>AND g.enabled=#{enabled}</if>",
        "ORDER BY g.code,g.id LIMIT #{limit} OFFSET #{offset}",
        "</script>"
    })
    List<Map<String, Object>> list(@Param("tenant") String tenant, @Param("pattern") String pattern,
                                   @Param("enabled") Boolean enabled, @Param("offset") int offset, @Param("limit") int limit);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:read", serviceKeys = {"id"}, serviceRead = true)
    @Select("SELECT BIN_TO_UUID(g.id) id,g.code,g.name,g.description,BIN_TO_UUID(g.organization_id) organization_id,g.enabled,g.version,g.updated_at,"
        + "(SELECT COUNT(*) FROM access_subject_group_member gm JOIN tenant_member m ON m.tenant_id=gm.tenant_id AND m.id=gm.member_id WHERE gm.tenant_id=g.tenant_id AND gm.group_id=g.id AND m.removed_at IS NULL) member_count,"
        + "(SELECT COUNT(*) FROM access_subject_group_role gr JOIN access_role r ON r.id=gr.role_id WHERE gr.tenant_id=g.tenant_id AND gr.group_id=g.id AND r.deleted_at IS NULL) role_count "
        + "FROM access_subject_group g WHERE g.tenant_id=UUID_TO_BIN(#{tenant}) AND g.id=UUID_TO_BIN(#{id})")
    Map<String, Object> findById(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Select("SELECT BIN_TO_UUID(id) id,code,name,description,BIN_TO_UUID(organization_id) organization_id,enabled,version,updated_at "
        + "FROM access_subject_group WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) FOR UPDATE")
    Map<String, Object> lockById(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:read", serviceKeys = {"id"}, serviceRead = true)
    @Select("SELECT BIN_TO_UUID(member_id) FROM access_subject_group_member WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND group_id=UUID_TO_BIN(#{id}) ORDER BY member_id")
    List<String> memberIds(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:read", serviceKeys = {"id"}, serviceRead = true)
    @Select("SELECT BIN_TO_UUID(role_id) FROM access_subject_group_role WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND group_id=UUID_TO_BIN(#{id}) ORDER BY role_id")
    List<String> roleIds(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Insert("INSERT INTO access_subject_group(id,tenant_id,code,name,description,organization_id,enabled,version,created_by,updated_by) "
        + "VALUES(UUID_TO_BIN(#{id}),UUID_TO_BIN(#{tenant}),#{code},#{name},#{description},UUID_TO_BIN(#{organizationId}),TRUE,1,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertGroup(@Param("tenant") String tenant, @Param("id") String id, @Param("code") String code,
                    @Param("name") String name, @Param("description") String description,
                    @Param("organizationId") String organizationId, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Update("UPDATE access_subject_group SET name=#{name},description=#{description},organization_id=UUID_TO_BIN(#{organizationId}),"
        + "version=version+1,updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6) "
        + "WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND version=#{version}")
    int updateGroup(@Param("tenant") String tenant, @Param("id") String id, @Param("name") String name,
                    @Param("description") String description, @Param("organizationId") String organizationId,
                    @Param("version") long version, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Update("UPDATE access_subject_group SET enabled=#{enabled},version=version+1,updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6) "
        + "WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND version=#{version}")
    int updateEnabled(@Param("tenant") String tenant, @Param("id") String id, @Param("enabled") boolean enabled,
                      @Param("version") long version, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Update("UPDATE access_subject_group SET version=version+1,updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6) "
        + "WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND version=#{version}")
    int bumpVersion(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Delete("DELETE FROM access_subject_group WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{id}) AND version=#{version}")
    int deleteGroup(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Delete("DELETE FROM access_subject_group_member WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND group_id=UUID_TO_BIN(#{id})")
    int clearMembers(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Insert({
        "<script>",
        "INSERT INTO access_subject_group_member(tenant_id,group_id,member_id,created_by,updated_by) VALUES",
        "<foreach collection='members' item='m' separator=','>(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{id}),UUID_TO_BIN(#{m}),UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))</foreach>",
        "</script>"
    })
    int insertMembers(@Param("tenant") String tenant, @Param("id") String id,
                      @Param("members") List<String> members, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Delete("DELETE FROM access_subject_group_role WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND group_id=UUID_TO_BIN(#{id})")
    int clearRoles(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Insert({
        "<script>",
        "INSERT INTO access_subject_group_role(tenant_id,group_id,role_id,created_by,updated_by) VALUES",
        "<foreach collection='roles' item='r' separator=','>(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{id}),UUID_TO_BIN(#{r}),UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))</foreach>",
        "</script>"
    })
    int insertRoles(@Param("tenant") String tenant, @Param("id") String id,
                    @Param("roles") List<String> roles, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", serviceOperation = "access.group:write", serviceKeys = {"id"})
    @Insert("INSERT INTO access_authorization_audit(scope_type,tenant_id,actor_account_id,action,target_type,target_id,reason,before_snapshot,after_snapshot,created_by,updated_by) "
        + "VALUES('TENANT',UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{actor}),#{action},'SUBJECT_GROUP',UUID_TO_BIN(#{id}),#{reason},CAST(#{before} AS JSON),CAST(#{after} AS JSON),UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    void insertAudit(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
                     @Param("action") String action, @Param("reason") String reason,
                     @Param("before") String before, @Param("after") String after);
}
