package com.appnexus.platform.persistence.platformscope;

import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.*;
import org.apache.ibatis.annotations.*;

/** 有效权限解释 Mapper；返回原始角色分支，由服务层按权限码聚合而不参与实际放行。 */
@Mapper
@PlatformScoped(tables={"access_account_role","access_member_role","access_role","access_role_permission","access_permission","access_permission_scope_type","access_role_data_policy","access_role_data_policy_organization","access_member_authorization","access_member_authorization_permission","access_member_authorization_organization","access_subject_group","access_subject_group_member","access_subject_group_role","identity_account","tenant_member","platform_tenant"})
public interface EffectiveAuthorizationMapper {
 @Select("SELECT p.code,a.enabled subject_enabled,BIN_TO_UUID(r.id) role_id,r.name role_name,r.status role_status,r.deleted_at,p.enabled permission_enabled,EXISTS(SELECT 1 FROM access_permission_scope_type st WHERE st.permission_id=p.id) requires_scope,dp.scope_type,BIN_TO_UUID(o.organization_id) organization_id FROM access_account_role ar JOIN identity_account a ON a.id=ar.account_id JOIN access_role r ON r.id=ar.role_id JOIN access_role_permission rp ON rp.role_id=r.id JOIN access_permission p ON p.id=rp.permission_id LEFT JOIN access_role_data_policy dp ON dp.role_id=r.id AND dp.permission_id=p.id LEFT JOIN access_role_data_policy_organization o ON o.role_id=dp.role_id AND o.permission_id=dp.permission_id WHERE ar.account_id=UUID_TO_BIN(#{account}) ORDER BY p.code,r.id,o.organization_id")
 List<Map<String,Object>> platform(String account);
 /** 调用方先通过管理端点核准目标成员，查询许可约束同一租户及目标；合并直接角色与启用用户组继承角色。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="access.scope:explain",serviceKeys={"member"},serviceRead=true)
 @Select("SELECT code,role_id,role_name,role_status,deleted_at,permission_enabled,requires_scope,scope_type,resource_type,scope_source,default_rules,organization_id,expired,current_permission,subject_enabled FROM ("
     + "SELECT p.code,BIN_TO_UUID(r.id) role_id,r.name role_name,r.status role_status,r.deleted_at,p.enabled permission_enabled,EXISTS(SELECT 1 FROM access_permission_scope_type st WHERE st.permission_id=p.id) requires_scope,"
     + "CASE WHEN (g.inherit_data_scope AND rd.permission_id IS NULL OR NOT g.inherit_data_scope AND ap.scope_type IS NULL) THEN JSON_UNQUOTE(JSON_EXTRACT(JSON_EXTRACT(CASE WHEN g.inherit_data_scope THEN r.object_scope_defaults ELSE g.object_scope_defaults END,CONCAT('$.',JSON_QUOTE(p.resource))),'$.scopeType')) WHEN g.inherit_data_scope THEN rd.scope_type ELSE ap.scope_type END scope_type,"
     + "CASE WHEN (g.inherit_data_scope AND rd.permission_id IS NULL OR NOT g.inherit_data_scope AND ap.scope_type IS NULL) THEN p.resource WHEN g.inherit_data_scope THEN rd.resource_type ELSE ap.resource_type END resource_type,"
     + "CASE WHEN (g.inherit_data_scope AND rd.permission_id IS NULL OR NOT g.inherit_data_scope AND ap.scope_type IS NULL) AND JSON_EXTRACT(CASE WHEN g.inherit_data_scope THEN r.object_scope_defaults ELSE g.object_scope_defaults END,CONCAT('$.',JSON_QUOTE(p.resource))) IS NOT NULL THEN IF(g.inherit_data_scope,'ROLE_DEFAULT','MEMBER_DEFAULT') WHEN g.inherit_data_scope AND rd.scope_type IS NOT NULL THEN 'ROLE_OVERRIDE' WHEN NOT g.inherit_data_scope AND ap.scope_type IS NOT NULL THEN 'MEMBER_OVERRIDE' END scope_source,"
     + "CAST(CASE WHEN (g.inherit_data_scope AND rd.permission_id IS NULL OR NOT g.inherit_data_scope AND ap.scope_type IS NULL) THEN JSON_EXTRACT(JSON_EXTRACT(CASE WHEN g.inherit_data_scope THEN r.object_scope_defaults ELSE g.object_scope_defaults END,CONCAT('$.',JSON_QUOTE(p.resource))),'$.rules') END AS CHAR) default_rules,"
     + "CASE WHEN g.inherit_data_scope THEN BIN_TO_UUID(ro.organization_id) ELSE BIN_TO_UUID(o.organization_id) END organization_id,"
     + "(g.expires_at IS NOT NULL AND g.expires_at<=CURRENT_TIMESTAMP(6)) expired,(rp.permission_id IS NOT NULL) current_permission,(m.enabled AND m.removed_at IS NULL AND a.enabled AND t.enabled) subject_enabled "
     + "FROM access_member_role mr JOIN tenant_member m ON m.tenant_id=mr.tenant_id AND m.id=mr.member_id JOIN identity_account a ON a.id=m.account_id JOIN platform_tenant t ON t.id=m.tenant_id "
     + "JOIN access_role r ON r.id=mr.role_id AND r.tenant_id=mr.tenant_id JOIN access_member_authorization g ON g.tenant_id=mr.tenant_id AND g.member_id=mr.member_id AND g.role_id=mr.role_id "
     + "JOIN access_role_permission rp ON rp.role_id=r.id JOIN access_permission p ON p.id=rp.permission_id "
     + "LEFT JOIN access_member_authorization_permission ap ON ap.tenant_id=g.tenant_id AND ap.member_id=g.member_id AND ap.role_id=g.role_id AND ap.permission_id=p.id "
     + "LEFT JOIN access_member_authorization_organization o ON o.tenant_id=ap.tenant_id AND o.member_id=ap.member_id AND o.role_id=ap.role_id AND o.permission_id=ap.permission_id "
     + "LEFT JOIN access_role_data_policy rd ON rd.role_id=r.id AND rd.permission_id=p.id AND g.inherit_data_scope=TRUE "
     + "LEFT JOIN access_role_data_policy_organization ro ON ro.role_id=rd.role_id AND ro.permission_id=rd.permission_id "
     + "WHERE mr.tenant_id=UUID_TO_BIN(#{tenant}) AND mr.member_id=UUID_TO_BIN(#{member}) "
     + "UNION ALL "
     + "SELECT p.code,BIN_TO_UUID(r.id) role_id,CONCAT(r.name,' [',grp.name,']') role_name,r.status role_status,r.deleted_at,p.enabled permission_enabled,EXISTS(SELECT 1 FROM access_permission_scope_type st WHERE st.permission_id=p.id) requires_scope,"
     + "CASE WHEN rd.permission_id IS NULL THEN JSON_UNQUOTE(JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults,CONCAT('$.',JSON_QUOTE(p.resource))),'$.scopeType')) ELSE rd.scope_type END scope_type,"
     + "CASE WHEN rd.permission_id IS NULL THEN p.resource ELSE rd.resource_type END resource_type,"
     + "CASE WHEN rd.permission_id IS NULL AND JSON_EXTRACT(r.object_scope_defaults,CONCAT('$.',JSON_QUOTE(p.resource))) IS NOT NULL THEN 'ROLE_DEFAULT' WHEN rd.scope_type IS NOT NULL THEN 'ROLE_OVERRIDE' END scope_source,"
     + "CAST(CASE WHEN rd.permission_id IS NULL THEN JSON_EXTRACT(JSON_EXTRACT(r.object_scope_defaults,CONCAT('$.',JSON_QUOTE(p.resource))),'$.rules') END AS CHAR) default_rules,"
     + "BIN_TO_UUID(ro.organization_id) organization_id,0 expired,1 current_permission,(m.enabled AND m.removed_at IS NULL AND a.enabled AND t.enabled) subject_enabled "
     + "FROM access_subject_group grp JOIN access_subject_group_member gm ON gm.tenant_id=grp.tenant_id AND gm.group_id=grp.id "
     + "JOIN access_subject_group_role gr ON gr.tenant_id=grp.tenant_id AND gr.group_id=grp.id "
     + "JOIN tenant_member m ON m.tenant_id=gm.tenant_id AND m.id=gm.member_id JOIN identity_account a ON a.id=m.account_id JOIN platform_tenant t ON t.id=m.tenant_id "
     + "JOIN access_role r ON r.id=gr.role_id AND r.tenant_id=grp.tenant_id JOIN access_role_permission rp ON rp.role_id=r.id JOIN access_permission p ON p.id=rp.permission_id "
     + "LEFT JOIN access_role_data_policy rd ON rd.role_id=r.id AND rd.permission_id=p.id "
     + "LEFT JOIN access_role_data_policy_organization ro ON ro.role_id=rd.role_id AND ro.permission_id=rd.permission_id "
     + "WHERE grp.enabled=TRUE AND gm.tenant_id=UUID_TO_BIN(#{tenant}) AND gm.member_id=UUID_TO_BIN(#{member})"
     + ") combined ORDER BY code,role_id,organization_id")
 List<Map<String,Object>> tenant(@Param("tenant") String tenant,@Param("member") String member);
}
