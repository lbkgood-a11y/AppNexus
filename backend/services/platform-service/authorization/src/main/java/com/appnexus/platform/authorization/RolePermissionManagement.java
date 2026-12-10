package com.appnexus.platform.authorization;

import java.util.Set;
import java.util.UUID;

/**
 * 角色功能权限全量配置端口；菜单树只是选择视图，持久化结果始终是独立权限 ID 集合。
 * 需要数据范围的权限必须通过功能权限与策略一体化接口提交，避免保存半成品授权。
 */
public interface RolePermissionManagement {
    /**
     * 角色当前权限配置。
     * @param permissionIds 已配置权限 ID 的不可变集合
     * @param roleVersion 角色乐观锁版本，覆盖保存时必须原样回传
     */
    record Assignment(Set<UUID> permissionIds, long roleVersion) {}

    /**
     * 单项结构化数据策略。
     * @param permissionId 本次完整权限集合中的权限 UUID
     * @param scopeType 目录实际支持的 ALL 或 RULES，其他类型禁止保存
     * @param resourceType 后端登记的资源类型
     * @param organizationIds 组织范围值；仅组织类范围必填，其他类型必须为空
     * @param rules RULES时必填1–20条；同条记录与条件AND，多条OR，其他类型必须为空
     */
    record DataPolicy(UUID permissionId, DataScopeAuthorization.ScopeType scopeType,
                      String resourceType, Set<UUID> organizationIds, java.util.List<DataGrantRules.Rule> rules) {
        /** 既有调用不携带组合规则。 */
        public DataPolicy(UUID permissionId,DataScopeAuthorization.ScopeType scopeType,String resourceType,Set<UUID> organizationIds){this(permissionId,scopeType,resourceType,organizationIds,java.util.List.of());}
        public DataPolicy {
            organizationIds=organizationIds==null?Set.of():Set.copyOf(organizationIds);
            rules=rules==null?java.util.List.of():java.util.List.copyOf(rules);
            if(scopeType==DataScopeAuthorization.ScopeType.RULES){rules=DataGrantRules.checked(rules);if(!organizationIds.isEmpty())throw new IllegalArgumentException("RULES cannot contain legacy organizations");}
            else if(!rules.isEmpty())throw new IllegalArgumentException("Rules require RULES scope");
        }
    }

    /**
     * 一个对象的默认记录范围。只有已具备功能权限且未配置覆盖的操作才继承。
     * @param scopeType 支持 ALL 或 RULES
     * @param rules RULES 的完整分支；ALL 取空列表
     */
    record ObjectScope(DataScopeAuthorization.ScopeType scopeType, java.util.List<DataGrantRules.Rule> rules) {
        public ObjectScope {
            java.util.Objects.requireNonNull(scopeType);
            rules = rules == null ? java.util.List.of() : java.util.List.copyOf(rules);
            if (!scopeType.configurable() || (scopeType != DataScopeAuthorization.ScopeType.RULES && !rules.isEmpty())) {
                throw new IllegalArgumentException("DATA_SCOPE_UNSUPPORTED");
            }
            if (scopeType == DataScopeAuthorization.ScopeType.RULES) rules = DataGrantRules.checked(rules);
        }
    }

    /** @param permissionIds 完整功能权限集合 @param dataPolicies 完整数据策略集合 @param roleVersion 角色乐观锁版本 @param fieldPolicies 强制字段展示限制，与普通授权合并后收口 @param dataAccessVersion 代码声明目录版本，Web保存时原样回传，过期拒绝覆盖 @param inheritingMemberCount 当前未到期且启用的继承成员数量，单位人；仅用于保存影响提示，不作为授权依据 */
    record AuthorizationAssignment(Set<UUID> permissionIds, Set<DataPolicy> dataPolicies, long roleVersion, Set<FieldSecurity.Policy> fieldPolicies, long inheritingMemberCount,String dataAccessVersion, java.util.Map<String,ObjectScope> objectScopes, Set<UUID> inheritedPermissionIds) {
        /** 旧授权模板缺省为仅含显式操作策略。 */
        public AuthorizationAssignment {
            objectScopes = objectScopes == null ? java.util.Map.of() : java.util.Map.copyOf(objectScopes);
            inheritedPermissionIds = inheritedPermissionIds == null ? Set.of() : Set.copyOf(inheritedPermissionIds);
        }
        /** 兼容仅包含显式操作策略的快照。 */
        public AuthorizationAssignment(Set<UUID> permissionIds, Set<DataPolicy> dataPolicies, long roleVersion, Set<FieldSecurity.Policy> fieldPolicies, long inheritingMemberCount, String dataAccessVersion) {
            this(permissionIds,dataPolicies,roleVersion,fieldPolicies,inheritingMemberCount,dataAccessVersion,java.util.Map.of(),Set.of());
        }
        /** 内部调用可省略目录版本；Web读取由目录实现填充。 */
        public AuthorizationAssignment(Set<UUID> permissionIds,Set<DataPolicy> dataPolicies,long roleVersion,Set<FieldSecurity.Policy> fieldPolicies,long inheritingMemberCount){this(permissionIds,dataPolicies,roleVersion,fieldPolicies,inheritingMemberCount,null);}
        /** 未查询影响人数的内部结果使用零；对外读取由持久化实现返回实际人数。 */
        public AuthorizationAssignment(Set<UUID> permissionIds,Set<DataPolicy> dataPolicies,long roleVersion,Set<FieldSecurity.Policy> fieldPolicies){this(permissionIds,dataPolicies,roleVersion,fieldPolicies,0);}
        /** 兼容旧调用，未配置额外字段限制。 */
        public AuthorizationAssignment(Set<UUID> permissionIds,Set<DataPolicy> dataPolicies,long roleVersion){this(permissionIds,dataPolicies,roleVersion,Set.of());}
    }

    /**
     * 查询角色权限。
     * @param context 已验证管理上下文；平台代管租户时 memberId 为空
     * @param roleId 当前管理域内的角色 UUID
     * @return 当前完整权限集合及角色版本
     */
    Assignment get(RoleManagement.Context context, UUID roleId);

    /** 返回角色完整功能权限、数据策略和乐观锁版本。 */
    AuthorizationAssignment getAuthorization(RoleManagement.Context context, UUID roleId);

    /**
     * 原子覆盖角色功能权限并追加审计。
     * @param context 已验证管理上下文
     * @param roleId 当前管理域内的角色 UUID
     * @param expectedRoleVersion 查询时获得的角色版本，必须大于等于 0
     * @param permissionIds 完整权限 ID 集合；空集合表示撤销全部功能权限
     * @param reason 变更原因，1–500 字符
     * @return 保存后的完整集合及新角色版本
     * @throws RoleManagementException 角色不存在、版本冲突或权限管理域不兼容
     */
    Assignment replace(RoleManagement.Context context, UUID roleId, long expectedRoleVersion,
                       Set<UUID> permissionIds, String reason);

    /**
     * 原子覆盖功能权限与结构化数据策略。
     * @param context 已验证管理上下文
     * @param roleId 当前管理域角色 UUID
     * @param expectedRoleVersion 查询所得角色版本
     * @param permissionIds 完整权限集合
     * @param dataPolicies 完整策略集合；所有要求范围的权限必须且只能出现一次
     * @param reason 变更原因，1–500 字符
     * @return 保存后的功能权限、策略和新角色版本
     */
    AuthorizationAssignment replaceAuthorization(RoleManagement.Context context, UUID roleId,
        long expectedRoleVersion, Set<UUID> permissionIds, Set<DataPolicy> dataPolicies, String reason);

    /** 原子保存功能、角色数据范围与强制字段限制；字段列表为 NULL 时保留旧限制以兼容旧客户端。 */
    AuthorizationAssignment replaceAuthorization(RoleManagement.Context context,UUID roleId,long expectedRoleVersion,
        Set<UUID> permissionIds,Set<DataPolicy> dataPolicies,Set<FieldSecurity.Policy> fieldPolicies,String reason);

    /**
     * 在同一角色版本事务内替换操作覆盖和对象默认。
     * @param context 可信管理上下文
     * @param roleId 管理域内目标角色
     * @param expectedRoleVersion 页面读取的角色版本
     * @param permissionIds 完整功能权限集合
     * @param overrides 显式操作策略
     * @param fieldPolicies 字段限制，null 沿用原设置
     * @param objectScopes 以统一目录主资源键标识的对象默认，空集合清除，null 保留角色原默认并使用旧逐操作快照契约
     * @param reason 授权变更原因
     * @return 包含生效操作、继承来源及默认策略的完整快照
     */
    AuthorizationAssignment replaceAuthorization(RoleManagement.Context context, UUID roleId,
        long expectedRoleVersion, Set<UUID> permissionIds, Set<DataPolicy> overrides,
        Set<FieldSecurity.Policy> fieldPolicies, java.util.Map<String,ObjectScope> objectScopes, String reason);

    /** 管理员读取本租户静态和扩展字段，用于统一授权中心及策略写前校验。 */
    java.util.List<FieldSecurity.Descriptor> fieldMetadata(RoleManagement.Context context);
}
