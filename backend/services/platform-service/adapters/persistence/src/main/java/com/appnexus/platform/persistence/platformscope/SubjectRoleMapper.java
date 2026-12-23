package com.appnexus.platform.persistence.platformscope;

import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.*;
import org.apache.ibatis.annotations.*;

/** 主体角色分配 Mapper；服务层按主体、角色、关系、审计的固定顺序持锁。 */
@Mapper
@PlatformScoped(tables={"identity_account","tenant_member","platform_tenant","access_role","access_account_role","access_member_role","access_member_authorization","access_authorization_audit","platform_administrator","access_effective_tenant_permission"})
public interface SubjectRoleMapper {
 /** 校验目标平台角色存在且未删除，并经平台权限门禁复核操作者。 */
 @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="access.role:grant")
 @Select("SELECT EXISTS(SELECT 1 FROM access_role WHERE id=UUID_TO_BIN(#{role}) AND scope_type='PLATFORM' AND tenant_id IS NULL AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM platform_administrator p WHERE p.account_id=UUID_TO_BIN(#{actor}) AND p.enabled=TRUE))")
 boolean platformRoleExists(@Param("actor") String actor,@Param("role") String role);
 /** 校验目标租户角色属于当前租户且未删除，防止跨租户枚举关联成员。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="access.role:members_read",serviceKeys={"role"},serviceRead=true)
 @Select("SELECT EXISTS(SELECT 1 FROM access_role WHERE id=UUID_TO_BIN(#{role}) AND scope_type='TENANT' AND tenant_id=UUID_TO_BIN(#{tenant}) AND deleted_at IS NULL)")
 boolean tenantRoleExists(@Param("tenant") String tenant,@Param("role") String role);
 /** 统计指定平台角色关联的账号总数，用于服务端分页。 */
 @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="access.role:grant")
 @Select({"<script>","SELECT COUNT(*) FROM access_account_role ar JOIN identity_account a ON a.id=ar.account_id WHERE ar.role_id=UUID_TO_BIN(#{role}) AND EXISTS(SELECT 1 FROM platform_administrator p WHERE p.account_id=UUID_TO_BIN(#{actor}) AND p.enabled=TRUE)",
  "<if test='pattern != null'>AND (a.display_name LIKE #{pattern} ESCAPE '\\\\' OR a.username LIKE #{pattern} ESCAPE '\\\\')</if>","</script>"})
 long countRoleAccounts(@Param("actor") String actor,@Param("role") String role,@Param("pattern") String pattern);
 /** 分页读取指定平台角色关联的账号摘要。 */
 @com.appnexus.persistence.mybatis.GuardedScope(platformActor="actor",platformPermission="access.role:grant")
 @Select({"<script>","SELECT BIN_TO_UUID(a.id) id,a.display_name name,a.username detail,a.enabled enabled FROM access_account_role ar JOIN identity_account a ON a.id=ar.account_id WHERE ar.role_id=UUID_TO_BIN(#{role}) AND EXISTS(SELECT 1 FROM platform_administrator p WHERE p.account_id=UUID_TO_BIN(#{actor}) AND p.enabled=TRUE)",
  "<if test='pattern != null'>AND (a.display_name LIKE #{pattern} ESCAPE '\\\\' OR a.username LIKE #{pattern} ESCAPE '\\\\')</if>",
  "ORDER BY a.display_name,a.id LIMIT #{limit} OFFSET #{offset}","</script>"})
 List<Map<String,Object>> roleAccounts(@Param("actor") String actor,@Param("role") String role,@Param("pattern") String pattern,@Param("offset") int offset,@Param("limit") int limit);
 /** 统计指定租户角色关联的未移除成员总数，用于服务端分页。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="access.role:members_read",serviceKeys={"role"},serviceRead=true)
 @Select({"<script>","SELECT COUNT(*) FROM access_member_role mr JOIN tenant_member m ON m.id=mr.member_id AND m.tenant_id=mr.tenant_id JOIN identity_account a ON a.id=m.account_id WHERE mr.tenant_id=UUID_TO_BIN(#{tenant}) AND mr.role_id=UUID_TO_BIN(#{role}) AND m.removed_at IS NULL",
  "<if test='pattern != null'>AND (a.display_name LIKE #{pattern} ESCAPE '\\\\' OR a.username LIKE #{pattern} ESCAPE '\\\\')</if>","</script>"})
 long countRoleMembers(@Param("tenant") String tenant,@Param("role") String role,@Param("pattern") String pattern);
 /** 分页读取指定租户角色关联的成员及其范围继承、有效期摘要。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="access.role:members_read",serviceKeys={"role"},serviceRead=true)
 @Select({"<script>","SELECT BIN_TO_UUID(m.id) id,a.display_name name,a.username detail,(m.enabled AND a.enabled) enabled,COALESCE(g.inherit_data_scope,TRUE) inherit_data_scope,g.expires_at expires_at FROM access_member_role mr JOIN tenant_member m ON m.id=mr.member_id AND m.tenant_id=mr.tenant_id JOIN identity_account a ON a.id=m.account_id LEFT JOIN access_member_authorization g ON g.tenant_id=mr.tenant_id AND g.member_id=mr.member_id AND g.role_id=mr.role_id WHERE mr.tenant_id=UUID_TO_BIN(#{tenant}) AND mr.role_id=UUID_TO_BIN(#{role}) AND m.removed_at IS NULL",
  "<if test='pattern != null'>AND (a.display_name LIKE #{pattern} ESCAPE '\\\\' OR a.username LIKE #{pattern} ESCAPE '\\\\')</if>",
  "ORDER BY a.display_name,m.id LIMIT #{limit} OFFSET #{offset}","</script>"})
 List<Map<String,Object>> roleMembers(@Param("tenant") String tenant,@Param("role") String role,@Param("pattern") String pattern,@Param("offset") int offset,@Param("limit") int limit);
 /** 只移除明确撤销的角色，避免全量重建覆盖保留角色的成员范围。 */
 @Delete("DELETE FROM access_member_role WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND member_id=UUID_TO_BIN(#{member}) AND role_id=UUID_TO_BIN(#{role})")
 int deleteMemberRole(@Param("tenant") String tenant,@Param("member") String member,@Param("role") String role);
 @Select("SELECT EXISTS(SELECT 1 FROM platform_administrator p JOIN identity_account a ON a.id=p.account_id WHERE p.account_id=UUID_TO_BIN(#{actor}) AND p.enabled=TRUE AND a.enabled=TRUE)") boolean platformAdministrator(String actor);
 @Select("SELECT EXISTS(SELECT 1 FROM access_effective_tenant_permission e WHERE e.tenant_id=UUID_TO_BIN(#{tenant}) AND e.member_id=UUID_TO_BIN(#{member}) AND e.account_id=UUID_TO_BIN(#{actor}) AND e.permission_code='organization.permission:grant')") boolean tenantAdministrator(@Param("actor") String actor,@Param("tenant") String tenant,@Param("member") String member);
 @Select("SELECT authority_version FROM identity_account WHERE id=UUID_TO_BIN(#{id}) AND enabled=TRUE FOR UPDATE") Long lockAccount(String id);
 @Select("SELECT authority_version FROM tenant_member WHERE id=UUID_TO_BIN(#{member}) AND tenant_id=UUID_TO_BIN(#{tenant}) AND enabled=TRUE FOR UPDATE") Long lockMember(@Param("tenant") String tenant,@Param("member") String member);
 @Select("SELECT BIN_TO_UUID(role_id) FROM access_account_role WHERE account_id=UUID_TO_BIN(#{id}) ORDER BY role_id") List<String> accountRoles(String id);
 @Select("SELECT BIN_TO_UUID(role_id) FROM access_member_role WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND member_id=UUID_TO_BIN(#{member}) ORDER BY role_id") List<String> memberRoles(@Param("tenant") String tenant,@Param("member") String member);
 @Select({"<script>","SELECT BIN_TO_UUID(id) FROM access_role WHERE scope_type=#{scope} AND deleted_at IS NULL AND status='ENABLED' AND id IN","<foreach collection='ids' item='id' open='(' separator=',' close=')'>UUID_TO_BIN(#{id})</foreach>","<if test=\"tenant != null\">AND tenant_id=UUID_TO_BIN(#{tenant})</if>","ORDER BY id FOR UPDATE","</script>"}) List<String> lockRoles(@Param("scope") String scope,@Param("tenant") String tenant,@Param("ids") List<String> ids);
 @Delete("DELETE FROM access_account_role WHERE account_id=UUID_TO_BIN(#{id})") int deleteAccountRoles(String id);
 @Insert({"<script>","INSERT INTO access_account_role(account_id,role_id,assigned_by) VALUES","<foreach collection='ids' item='id' separator=','>(UUID_TO_BIN(#{target}),UUID_TO_BIN(#{id}),UUID_TO_BIN(#{actor}))</foreach>","</script>"}) int insertAccountRoles(@Param("target") String target,@Param("actor") String actor,@Param("ids") List<String> ids);
 @Insert({"<script>","INSERT INTO access_member_role(tenant_id,member_id,role_id,assigned_by) VALUES","<foreach collection='ids' item='id' separator=','>(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{target}),UUID_TO_BIN(#{id}),UUID_TO_BIN(#{actor}))</foreach>","</script>"}) int insertMemberRoles(@Param("tenant") String tenant,@Param("target") String target,@Param("actor") String actor,@Param("ids") List<String> ids);
 @Update("UPDATE identity_account SET authority_version=authority_version+1 WHERE id=UUID_TO_BIN(#{id}) AND authority_version=#{version}") int bumpAccount(@Param("id") String id,@Param("version") long version);
 @Update("UPDATE tenant_member SET authority_version=authority_version+1 WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{member}) AND authority_version=#{version}") int bumpMember(@Param("tenant") String tenant,@Param("member") String member,@Param("version") long version);
 /** 在原业务事务中记录追踪关联；非 HTTP 执行的关联字段留空。 */
 default void audit(String scope,String tenant,String actor,String action,String targetType,String target,String reason,String before,String after) {
  var request = com.appnexus.platform.audit.AuditRequestContext.current();
  if (request != null) request.markRecorded();
  insertRequestAudit(scope,tenant,actor,action,targetType,target,reason,before,after, request == null ? null : request.getTraceId(),
      request == null ? null : request.getRequestKey());
 }
 @Insert("INSERT INTO access_authorization_audit(scope_type,tenant_id,actor_account_id,action,target_type,target_id,reason,before_snapshot,after_snapshot,trace_id,request_key) VALUES(#{scope},UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{actor}),#{action},#{targetType},UUID_TO_BIN(#{target}),#{reason},CAST(#{before} AS JSON),CAST(#{after} AS JSON),#{trace},UUID_TO_BIN(#{requestKey}))") void insertRequestAudit(@Param("scope") String scope,@Param("tenant") String tenant,@Param("actor") String actor,@Param("action") String action,@Param("targetType") String targetType,@Param("target") String target,@Param("reason") String reason,@Param("before") String before,@Param("after") String after,@Param("trace") String trace,@Param("requestKey") String requestKey);
}
