package com.appnexus.platform.persistence.platformscope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.*;
import org.apache.ibatis.annotations.*;
/** 数据范围解析 Mapper；只返回已通过有效主体、角色和权限连接验证的结构化策略。 */
@Mapper
@PlatformScoped(tables={"identity_account","platform_tenant","tenant_member","organization_capability_grant","access_member_role","access_member_permission","access_role","access_role_permission","access_permission","access_role_data_policy","access_role_data_policy_organization","tenant_organization_unit","access_member_authorization","access_member_authorization_permission","access_member_authorization_organization","access_subject_group","access_subject_group_member","access_subject_group_role"})
public interface DataScopeMapper {
 /** 归属候选只读取可信租户启用组织，不借用组织管理权限或返回成员资料。 */
 @Select("SELECT BIN_TO_UUID(id) id,name FROM tenant_organization_unit WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND enabled=TRUE ORDER BY name,id")
 List<Map<String,Object>> organizationOptions(String tenant);

 /** 递归只沿当前租户父子关系展开；UNION DISTINCT 消除多根重叠和历史环，避免重复及无界递归。 */
 @Select({"<script>","WITH RECURSIVE allowed(id) AS (SELECT id FROM tenant_organization_unit WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id IN","<foreach collection='roots' item='root' open='(' separator=',' close=')'>UUID_TO_BIN(#{root})</foreach>","UNION DISTINCT SELECT child.id FROM tenant_organization_unit child JOIN allowed parent ON child.parent_id=parent.id WHERE child.tenant_id=UUID_TO_BIN(#{tenant})) SELECT BIN_TO_UUID(id) FROM allowed","</script>"})
 List<String> descendants(@Param("tenant") String tenant,@Param("roots") List<String> roots);
 /** 合并直接角色分配（支持成员覆盖或继承）与启用用户组批量授予角色（实时继承角色当前范围）。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="access.scope:resolve",serviceKeys={"account","member","code","resource"},serviceRead=true)
 @Select("SELECT scope_type,rules_json,organization_id,object_default FROM ("
     + "SELECT CASE WHEN g.inherit_data_scope AND rd.permission_id IS NULL THEN JSON_UNQUOTE(JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.scopeType')) WHEN g.inherit_data_scope THEN rd.scope_type WHEN dp.scope_type IS NULL THEN JSON_UNQUOTE(JSON_EXTRACT(JSON_EXTRACT(g.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.scopeType')) ELSE dp.scope_type END scope_type,"
     + "CAST(CASE WHEN g.inherit_data_scope AND rd.permission_id IS NULL THEN JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.rules') WHEN g.inherit_data_scope THEN rd.rules_json WHEN dp.scope_type IS NULL THEN JSON_EXTRACT(JSON_EXTRACT(g.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.rules') ELSE dp.rules_json END AS CHAR) rules_json,"
     + "CASE WHEN g.inherit_data_scope THEN BIN_TO_UUID(ro.organization_id) ELSE BIN_TO_UUID(o.organization_id) END organization_id,"
     + "CASE WHEN g.inherit_data_scope AND rd.permission_id IS NULL OR NOT g.inherit_data_scope AND dp.scope_type IS NULL THEN 1 ELSE 0 END object_default "
     + "FROM tenant_member m JOIN identity_account a ON a.id=m.account_id JOIN platform_tenant t ON t.id=m.tenant_id "
     + "JOIN access_member_role mr ON mr.tenant_id=m.tenant_id AND mr.member_id=m.id "
     + "JOIN access_role r ON r.id=mr.role_id AND r.tenant_id=m.tenant_id "
     + "JOIN access_role_permission rp ON rp.role_id=r.id JOIN access_permission p ON p.id=rp.permission_id "
     + "JOIN access_member_authorization g ON g.tenant_id=mr.tenant_id AND g.member_id=mr.member_id AND g.role_id=mr.role_id "
     + "LEFT JOIN access_member_authorization_permission dp ON dp.tenant_id=g.tenant_id AND dp.member_id=g.member_id AND dp.role_id=g.role_id AND dp.permission_id=p.id "
     + "LEFT JOIN access_member_authorization_organization o ON o.tenant_id=dp.tenant_id AND o.member_id=dp.member_id AND o.role_id=dp.role_id AND o.permission_id=dp.permission_id "
     + "LEFT JOIN access_role_data_policy rd ON rd.role_id=r.id AND rd.permission_id=p.id AND g.inherit_data_scope=TRUE "
     + "LEFT JOIN access_role_data_policy_organization ro ON ro.role_id=rd.role_id AND ro.permission_id=rd.permission_id "
     + "WHERE (g.expires_at IS NULL OR g.expires_at>CURRENT_TIMESTAMP(6)) AND m.tenant_id=UUID_TO_BIN(#{tenant}) AND m.id=UUID_TO_BIN(#{member}) AND m.account_id=UUID_TO_BIN(#{account}) "
     + "AND m.enabled=TRUE AND m.removed_at IS NULL AND a.enabled=TRUE AND t.enabled=TRUE AND r.status='ENABLED' AND r.deleted_at IS NULL AND p.enabled=TRUE AND p.code=#{code} AND p.scope_type='TENANT' AND r.scope_type='TENANT' "
     + "AND ((CASE WHEN g.inherit_data_scope THEN rd.resource_type ELSE dp.resource_type END)=#{resource} OR (g.inherit_data_scope AND rd.permission_id IS NULL AND JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))) IS NOT NULL) OR (NOT g.inherit_data_scope AND dp.scope_type IS NULL AND JSON_EXTRACT(g.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))) IS NOT NULL)) "
     + "UNION ALL "
     + "SELECT CASE WHEN rd.permission_id IS NULL THEN JSON_UNQUOTE(JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.scopeType')) ELSE rd.scope_type END scope_type,"
     + "CAST(CASE WHEN rd.permission_id IS NULL THEN JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))),'$.rules') ELSE rd.rules_json END AS CHAR) rules_json,"
     + "BIN_TO_UUID(ro.organization_id) organization_id,"
     + "CASE WHEN rd.permission_id IS NULL THEN 1 ELSE 0 END object_default "
     + "FROM tenant_member m JOIN identity_account a ON a.id=m.account_id JOIN platform_tenant t ON t.id=m.tenant_id "
     + "JOIN access_subject_group_member gm ON gm.tenant_id=m.tenant_id AND gm.member_id=m.id "
     + "JOIN access_subject_group grp ON grp.tenant_id=gm.tenant_id AND grp.id=gm.group_id AND grp.enabled=TRUE "
     + "JOIN access_subject_group_role gr ON gr.tenant_id=grp.tenant_id AND gr.group_id=grp.id "
     + "JOIN access_role r ON r.id=gr.role_id AND r.tenant_id=m.tenant_id "
     + "JOIN access_role_permission rp ON rp.role_id=r.id JOIN access_permission p ON p.id=rp.permission_id "
     + "LEFT JOIN access_role_data_policy rd ON rd.role_id=r.id AND rd.permission_id=p.id "
     + "LEFT JOIN access_role_data_policy_organization ro ON ro.role_id=rd.role_id AND ro.permission_id=rd.permission_id "
     + "WHERE m.tenant_id=UUID_TO_BIN(#{tenant}) AND m.id=UUID_TO_BIN(#{member}) AND m.account_id=UUID_TO_BIN(#{account}) "
     + "AND m.enabled=TRUE AND m.removed_at IS NULL AND a.enabled=TRUE AND t.enabled=TRUE AND r.status='ENABLED' AND r.deleted_at IS NULL AND p.enabled=TRUE AND p.code=#{code} AND p.scope_type='TENANT' AND r.scope_type='TENANT' "
     + "AND (rd.resource_type=#{resource} OR (rd.permission_id IS NULL AND JSON_EXTRACT(r.object_scope_defaults, CONCAT('$.',JSON_QUOTE(#{resource}))) IS NOT NULL))"
     + ") merged ORDER BY scope_type,organization_id")
 List<Map<String,Object>> policies(@Param("account") String account,@Param("tenant") String tenant,@Param("member") String member,@Param("code") String code,@Param("resource") String resource);
}
