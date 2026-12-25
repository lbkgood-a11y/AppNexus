package com.appnexus.platform.persistence.platformscope;

import com.appnexus.platform.authorization.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 成员授权快照用例；成员行锁、角色行锁、快照替换、版本和审计处于同一事务。 */
@Service
public class MyBatisMemberAuthorizationManagement implements MemberAuthorizationManagement {
    private final SubjectRoleManagement subjects;
    private final RolePermissionManagement roles;
    private final SubjectRoleMapper subjectMapper;
    private final RolePermissionMapper roleMapper;
    private final MemberAuthorizationMapper mapper;
    private final com.appnexus.platform.configuration.BusinessValueCatalog businessValues;
    private final DataAccessCatalog catalog;
    private final ScopedWriteGate sqlGate;

    public MyBatisMemberAuthorizationManagement(SubjectRoleManagement subjects,RolePermissionManagement roles,
            SubjectRoleMapper subjectMapper,RolePermissionMapper roleMapper,MemberAuthorizationMapper mapper,DataAccessCatalog catalog,com.appnexus.platform.configuration.BusinessValueCatalog businessValues,ScopedWriteGate sqlGate) {
        this.sqlGate=sqlGate;
        this.businessValues=businessValues;this.catalog=catalog;this.subjects=subjects;this.roles=roles;this.subjectMapper=subjectMapper;this.roleMapper=roleMapper;this.mapper=mapper;
    }

    @Override @Transactional public Assignment get(RoleManagement.Context context,UUID memberId) {
        var assignment=subjects.memberRoles(context,memberId);
        return read(context,memberId,assignment.authorityVersion());
    }

    @Override @Transactional public Assignment replace(RoleManagement.Context context,UUID memberId,Grant grant,long expectedVersion,String reason) {
        Objects.requireNonNull(grant);Objects.requireNonNull(grant.roleId());Objects.requireNonNull(grant.permissionIds());Objects.requireNonNull(grant.dataPolicies());
        if(reason==null||reason.isBlank()||reason.trim().length()>500||expectedVersion<0)throw new IllegalArgumentException("授权版本或原因无效");
        var assigned=subjects.memberRoles(context,memberId);
        if(assigned.authorityVersion()!=expectedVersion)throw error("AUTHORITY_VERSION_CONFLICT","成员授权已变化，请重新读取");
        if(!assigned.roleIds().contains(grant.roleId()))throw error("AUTHORIZATION_NOT_FOUND","该成员未分配此角色");
        var role=roles.getAuthorization(context,grant.roleId());
        if(role.roleVersion()!=grant.roleVersion())throw error("ROLE_VERSION_CONFLICT","角色已变化，请重新读取");
        if(!role.permissionIds().equals(grant.permissionIds()))throw error("PERMISSION_SCOPE_MISMATCH","功能权限由角色统一管理，请重新读取当前角色权限");
        String tenant=context.tenantId().toString(),member=memberId.toString(),roleId=grant.roleId().toString();
        sqlGate.authorizeServiceRead(context.tenantId(), "access.role:validate_organizations", List.of(tenant), () -> true);
        var required=grant.permissionIds().isEmpty()?Set.<UUID>of():roleMapper.scopedPermissions(strings(grant.permissionIds())).stream().map(UUID::fromString).collect(java.util.stream.Collectors.toSet());
        var policies=new HashMap<UUID,RolePermissionManagement.DataPolicy>();
        for(var policy:grant.inheritDataScope()?Set.<RolePermissionManagement.DataPolicy>of():grant.dataPolicies()) {
            Objects.requireNonNull(policy);Objects.requireNonNull(policy.permissionId());Objects.requireNonNull(policy.scopeType());Objects.requireNonNull(policy.organizationIds());
            if(!required.contains(policy.permissionId())||policies.putIfAbsent(policy.permissionId(),policy)!=null)throw new IllegalArgumentException("数据策略必须唯一对应本分支已选权限");
            DataGrantPolicySupport.validateOperationPolicy(
                    context.tenantId(), policy, catalog, roleMapper, businessValues);
        }
        var before = read(context, memberId, expectedVersion);
        var current = before.grants().stream().filter(branch -> branch.roleId().equals(grant.roleId()))
                .findFirst().orElseThrow(() -> error("AUTHORIZATION_NOT_FOUND", "成员授权分支不存在"));
        var previous = current.inheritDataScope() ? Map.<String,RolePermissionManagement.ObjectScope>of()
                : current.objectScopes();
        var defaults = grant.inheritDataScope() ? Map.<String,RolePermissionManagement.ObjectScope>of()
                : grant.objectScopes() == null ? previous : grant.objectScopes();
        if (!grant.inheritDataScope()) {
            var overrides = Set.copyOf(policies.values());
            if (grant.objectScopes() != null && !defaults.equals(previous)) {
                DataGrantPolicySupport.validateObjectDefaults(context, required, defaults, previous, catalog, roleMapper, businessValues);
            }
            var covered = new HashSet<>(policies.keySet());
            if (grant.objectScopes() != null) {
                covered.addAll(DataGrantPolicySupport.inheritedPolicies(context, required, overrides, defaults,
                        true, catalog, roleMapper, businessValues).keySet());
            }
            if (!covered.equals(required)) throw error("DATA_SCOPE_REQUIRED", "请完成全部已选权限的数据范围");
        }
        // 已核对成员管理权、成员版本、目标角色和角色版本，自定义范围只可写入本分支。
        sqlGate.authorizeServiceOperation(context.tenantId(), "access.member:scope_write",
                List.of(member, roleId), () -> true);
        mapper.clear(tenant,member,roleId);
        for(UUID permission:grant.permissionIds()) {
            var policy=policies.get(permission);
            mapper.permission(tenant,member,roleId,permission.toString(),policy==null?null:policy.scopeType().name(),policy==null?null:policy.resourceType());
            if(policy!=null&&policy.scopeType()==DataScopeAuthorization.ScopeType.RULES)mapper.rules(tenant,member,roleId,permission.toString(),DataGrantPolicySupport.encode(policy.rules()),context.actorAccountId().toString());
        }
        mapper.update(tenant,member,roleId,role.roleVersion(),grant.expiresAt()==null?null:java.sql.Timestamp.from(grant.expiresAt()),grant.inheritDataScope(),context.actorAccountId().toString(), DataGrantPolicySupport.encodeObjectScopes(defaults));
        if(subjectMapper.bumpMember(tenant,member,expectedVersion)!=1)throw error("AUTHORITY_VERSION_CONFLICT","成员授权版本冲突");
        var result=read(context,memberId,expectedVersion+1);
        subjectMapper.audit("TENANT",tenant,context.actorAccountId().toString(),"MEMBER_ROLES_REPLACED","MEMBER",member,reason.trim(),json(before),json(result));
        return result;
    }

    private Assignment read(RoleManagement.Context context,UUID member,long version) {
        UUID tenant = context.tenantId();
        // 调用者在同一事务中已通过 memberRoles 锁定并复核目标成员。
        sqlGate.authorizeServiceRead(tenant, "access.member:scope_read", List.of(member.toString()), () -> true);
        var grouped=new LinkedHashMap<UUID,List<Map<String,Object>>>();
        for(var row:mapper.list(tenant.toString(),member.toString()))grouped.computeIfAbsent(UUID.fromString((String)row.get("role_id")),ignored->new ArrayList<>()).add(row);
        var grants=new ArrayList<Grant>();
        for(var entry:grouped.entrySet()) {
            var permissions=new HashSet<UUID>(roleMapper.permissions(entry.getKey().toString()).stream().map(UUID::fromString).toList());var policies=new LinkedHashMap<UUID,RolePermissionManagement.DataPolicy>();
            for(var row:entry.getValue()) {
                if(row.get("permission_id")==null)continue;
                UUID id=UUID.fromString((String)row.get("permission_id"));if(!permissions.contains(id))continue;
                if(row.get("scope_type")==null)continue;
                var organizations=new HashSet<UUID>();if(policies.containsKey(id))organizations.addAll(policies.get(id).organizationIds());
                if(row.get("organization_id")!=null)organizations.add(UUID.fromString((String)row.get("organization_id")));
                policies.put(id,new RolePermissionManagement.DataPolicy(id,DataScopeAuthorization.ScopeType.valueOf((String)row.get("scope_type")),(String)row.get("resource_type"),Set.copyOf(organizations),DataGrantPolicySupport.decode(row.get("rules_json"))));
            }
            var first=entry.getValue().get(0);Object expires=first.get("expires_at");
            Instant instant=expires==null?null:expires instanceof java.sql.Timestamp timestamp?timestamp.toInstant():((java.time.LocalDateTime)expires).toInstant(java.time.ZoneOffset.UTC);
            boolean inherit=Boolean.TRUE.equals(first.get("inherit_data_scope")) || first.get("inherit_data_scope") instanceof Number flag && flag.intValue()!=0;
            // 继承只投影当前已授予功能的数据范围，不跨角色拼接或增加成员功能。
            if(inherit) {
                policies.clear();
                for(var row:roleMapper.policies(entry.getKey().toString())) {
                    UUID id=UUID.fromString((String)row.get("permission_id"));
                    if(!permissions.contains(id))continue;
                    var organizations=new HashSet<UUID>();
                    if(policies.containsKey(id))organizations.addAll(policies.get(id).organizationIds());
                    if(row.get("organization_id")!=null)organizations.add(UUID.fromString((String)row.get("organization_id")));
                    policies.put(id,new RolePermissionManagement.DataPolicy(id,DataScopeAuthorization.ScopeType.valueOf((String)row.get("scope_type")),(String)row.get("resource_type"),Set.copyOf(organizations),DataGrantPolicySupport.decode(row.get("rules_json"))));
                }
            }
            var defaults = DataGrantPolicySupport.decodeObjectScopes(first.get("object_scope_defaults"));
            var inherited = DataGrantPolicySupport.inheritedPolicies(context, permissions, Set.copyOf(policies.values()),
                    defaults, false, catalog, roleMapper, businessValues);
            policies.putAll(inherited);
            grants.add(new Grant(entry.getKey(),Set.copyOf(permissions),Set.copyOf(policies.values()),instant,
                    ((Number)first.get("role_version")).longValue(),inherit,defaults,inherited.keySet()));
        }
        return new Assignment(List.copyOf(grants),version);
    }

    private List<String> strings(Collection<UUID> ids){return ids.stream().map(UUID::toString).sorted().toList();}
    /** 快照包含授权UUID、受控条件配置与有效期，完整记录规则变更；不读取业务记录原文、主体资料或凭据。 */
    private String json(Assignment assignment){
        var grants=assignment.grants().stream().map(grant->{
            var snapshot=new LinkedHashMap<String,Object>();
            snapshot.put("roleId",grant.roleId());snapshot.put("roleVersion",grant.roleVersion());
            snapshot.put("inheritDataScope",grant.inheritDataScope());snapshot.put("expiresAt",grant.expiresAt()==null?null:grant.expiresAt().toString());
            snapshot.put("permissions",grant.permissionIds());snapshot.put("policies",grant.dataPolicies());
            snapshot.put("objectScopes",grant.objectScopes());
            snapshot.put("inheritedPermissionIds",grant.inheritedPermissionIds());
            return snapshot;
        }).toList();
        try{return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("version",assignment.authorityVersion(),"grants",grants));}
        catch(Exception e){throw new IllegalStateException("AUTHORIZATION_AUDIT_FAILED",e);}
    }
    private RoleManagementException error(String code,String message){return new RoleManagementException(code,message);}
}
