package com.appnexus.platform.persistence.platformscope;

import com.appnexus.platform.authorization.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 从已授权的角色分支（含用户组继承分支）解析账号、人员、组织及仓库动态范围。
 * 任一动态参数所需的可信身份或归属缺失时整条 AND 分支失败关闭，绝不退化为 ALL。
 */
@Service
public class MyBatisDataScopeAuthorization implements DataScopeAuthorization {
    private final DataScopeMapper mapper;
    private final DataAccessCatalog catalog;
    private final AccessAuthorization access;
    private final ScopedWriteGate sqlGate;
    private final SubjectScopeFacts scopeFacts;

    /** 单测及无外部归属事实端口场景使用；缺失事实时组织/仓库动态条件按空集合失败关闭。 */
    public MyBatisDataScopeAuthorization(DataScopeMapper mapper, DataAccessCatalog catalog,
                                         AccessAuthorization access, ScopedWriteGate sqlGate) {
        this(mapper, catalog, access, sqlGate, (SubjectScopeFacts) null);
    }

    /** 生产装配构造函数，延迟注入领域归属事实端口以解析组织主体及组织/仓库动态参数。 */
    @Autowired
    public MyBatisDataScopeAuthorization(DataScopeMapper mapper, DataAccessCatalog catalog,
                                         AccessAuthorization access, ScopedWriteGate sqlGate,
                                         ObjectProvider<SubjectScopeFacts> scopeFactsProvider) {
        this(mapper, catalog, access, sqlGate, scopeFactsProvider == null ? null : scopeFactsProvider.getIfAvailable());
    }

    /** 允许单测直接传入自定义 SubjectScopeFacts 实现验证动态组织、子树与仓库求值。 */
    public MyBatisDataScopeAuthorization(DataScopeMapper mapper, DataAccessCatalog catalog,
                                         AccessAuthorization access, ScopedWriteGate sqlGate,
                                         SubjectScopeFacts scopeFacts) {
        this.access = access;
        this.sqlGate = sqlGate;
        this.mapper = mapper;
        this.catalog = catalog;
        this.scopeFacts = scopeFacts;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public DataScope resolveDataScope(AccessAuthorization.Subject subject, String code, String resource) {
        if (subject == null || subject.accountId() == null || subject.tenantId() == null
                || subject.memberId() == null || code == null || resource == null
                || !resource.matches("[a-z][a-z0-9.]*")) return DataScope.deny();

        if (!access.hasPermission(subject, code)) return DataScope.deny();
        sqlGate.authorizeServiceRead(subject.tenantId(), "access.scope:resolve",
                List.of(subject.accountId().toString(), subject.memberId().toString(), code, resource),
                () -> true);
        var policies = mapper.policies(subject.accountId().toString(), subject.tenantId().toString(),
                subject.memberId().toString(), code, resource);
        if (policies.stream().anyMatch(policy -> "ALL".equals(policy.get("scope_type"))
                && (!objectDefault(policy) || catalog.supports(code, resource, ScopeType.ALL)))) {
            return new DataScope(ScopeType.ALL, Set.of());
        }

        var rules = new ArrayList<DataGrantRules.Rule>();
        var processed = new HashSet<String>();
        // 同次解析内按需懒加载主体组织、组织子树与仓库集合，不跨请求缓存。
        Set<UUID> cachedMemberOrgs = null;
        List<String> cachedSubtree = null;
        List<String> cachedWarehouses = null;

        for (var policy : policies) {
            if (!"RULES".equals(policy.get("scope_type"))) continue;
            boolean inherited = objectDefault(policy);
            if (inherited && !catalog.supports(code, resource, ScopeType.RULES)) continue;
            Object json = policy.get("rules_json");
            // 同内容的显式覆盖仍要按原契约校验，不能被无效的继承分支遮蔽。
            if (!processed.add(inherited + ":" + Objects.toString(json, ""))) continue;
            var declared = DataGrantPolicySupport.decode(json);
            try {
                catalog.validateRules(code, resource, declared);
            } catch (IllegalArgumentException unsupported) {
                if (inherited) continue;
                throw unsupported;
            }
            for (var rule : declared) {
                if (rule.subjectType() == DataGrantRules.SubjectType.ORGANIZATION && cachedMemberOrgs == null) {
                    cachedMemberOrgs = resolveMemberOrganizations(subject);
                }
                if (!DataGrantRules.matchesSubject(rule, subject.memberId(), cachedMemberOrgs)) continue;

                var resolvedConditions = new ArrayList<DataGrantRules.Condition>(rule.conditions().size());
                boolean branchSatisfiable = true;
                for (var condition : rule.conditions()) {
                    if (condition.parameter() == null) {
                        resolvedConditions.add(condition);
                        continue;
                    }
                    switch (condition.parameter()) {
                        case CURRENT_ACCOUNT -> resolvedConditions.add(new DataGrantRules.Condition(
                                condition.field(), DataGrantRules.Operator.EQ, List.of(subject.accountId().toString())));
                        case CURRENT_PERSON -> {
                            if (subject.personId() == null) {
                                branchSatisfiable = false;
                            } else {
                                resolvedConditions.add(new DataGrantRules.Condition(
                                        condition.field(), DataGrantRules.Operator.EQ, List.of(subject.personId().toString())));
                            }
                        }
                        case CURRENT_ORGANIZATION -> {
                            var orgs = currentOrganizations(subject, cachedMemberOrgs);
                            if (orgs == null) {
                                cachedMemberOrgs = resolveMemberOrganizations(subject);
                                orgs = currentOrganizations(subject, cachedMemberOrgs);
                            }
                            if (orgs.isEmpty()) {
                                branchSatisfiable = false;
                            } else {
                                var values = orgs.stream().map(UUID::toString).sorted().toList();
                                resolvedConditions.add(new DataGrantRules.Condition(
                                        condition.field(),
                                        values.size() == 1 ? DataGrantRules.Operator.EQ : DataGrantRules.Operator.RESOLVED_IN,
                                        values));
                            }
                        }
                        case CURRENT_ORGANIZATION_SUBTREE -> {
                            if (cachedSubtree == null) {
                                var roots = currentOrganizations(subject, cachedMemberOrgs);
                                if (roots == null) {
                                    cachedMemberOrgs = resolveMemberOrganizations(subject);
                                    roots = currentOrganizations(subject, cachedMemberOrgs);
                                }
                                cachedSubtree = roots.isEmpty() ? List.of()
                                        : mapper.descendants(subject.tenantId().toString(),
                                                roots.stream().map(UUID::toString).sorted().toList())
                                                .stream().distinct().sorted().toList();
                            }
                            if (cachedSubtree.isEmpty()) {
                                branchSatisfiable = false;
                            } else {
                                resolvedConditions.add(new DataGrantRules.Condition(
                                        condition.field(), DataGrantRules.Operator.RESOLVED_IN, cachedSubtree));
                            }
                        }
                        case CURRENT_WAREHOUSE -> {
                            if (cachedWarehouses == null) {
                                if (cachedSubtree == null) {
                                    var roots = currentOrganizations(subject, cachedMemberOrgs);
                                    if (roots == null) {
                                        cachedMemberOrgs = resolveMemberOrganizations(subject);
                                        roots = currentOrganizations(subject, cachedMemberOrgs);
                                    }
                                    cachedSubtree = roots.isEmpty() ? List.of()
                                            : mapper.descendants(subject.tenantId().toString(),
                                                    roots.stream().map(UUID::toString).sorted().toList())
                                                    .stream().distinct().sorted().toList();
                                }
                                if (cachedSubtree.isEmpty() || scopeFacts == null) {
                                    cachedWarehouses = List.of();
                                } else {
                                    var subtreeUuids = cachedSubtree.stream().map(UUID::fromString)
                                            .collect(java.util.stream.Collectors.toUnmodifiableSet());
                                    cachedWarehouses = scopeFacts.organizationWarehouses(subject.tenantId(), subtreeUuids)
                                            .stream().map(UUID::toString).sorted().toList();
                                }
                            }
                            if (cachedWarehouses.isEmpty()) {
                                branchSatisfiable = false;
                            } else {
                                resolvedConditions.add(new DataGrantRules.Condition(
                                        condition.field(), DataGrantRules.Operator.RESOLVED_IN, cachedWarehouses));
                            }
                        }
                    }
                    if (!branchSatisfiable) break;
                }
                if (!branchSatisfiable) continue;
                rules.add(new DataGrantRules.Rule(rule.subjectType(), rule.subjectIds(),
                        rule.recordIds(), resolvedConditions, rule.allRecords()));
            }
        }
        return rules.isEmpty() ? DataScope.deny() : new DataScope(ScopeType.RULES, Set.of(), rules);
    }

    /** 优先使用请求显式选定并复核的当前组织；未显式选定组织时使用该成员全部有效任职组织。 */
    private static Set<UUID> currentOrganizations(AccessAuthorization.Subject subject, Set<UUID> loadedMemberOrgs) {
        if (subject.organizationId() != null) return Set.of(subject.organizationId());
        return loadedMemberOrgs;
    }

    private Set<UUID> resolveMemberOrganizations(AccessAuthorization.Subject subject) {
        var result = new LinkedHashSet<UUID>();
        if (subject.organizationId() != null) result.add(subject.organizationId());
        if (scopeFacts != null) {
            var fromFacts = scopeFacts.memberOrganizations(subject.tenantId(), subject.memberId());
            if (fromFacts != null) result.addAll(fromFacts);
        }
        return Set.copyOf(result);
    }

    /** MySQL 的 CASE 标记区分显式策略与继承范围；旧测试及显式策略没有该标记。 */
    private static boolean objectDefault(Map<String, Object> policy) {
        return policy.get("object_default") instanceof Number flag && flag.intValue() == 1;
    }
}
