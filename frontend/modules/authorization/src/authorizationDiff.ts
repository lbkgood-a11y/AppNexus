import type { DataDimension, DataGrantRule, DataPolicy, FieldDescriptor, FieldPolicy, ObjectScope } from "./index";

/** 角色授权保存前的结构化差异摘要，仅用于管理员复核，不替代后端版本及权威校验。 */
export interface RoleAuthorizationDiff {
  addedPermissions: number;
  removedPermissions: number;
  changedDataPolicies: number;
  changedObjectScopes: number;
  addedFieldPolicies: number;
  changedFieldPolicies: number;
  removedFieldPolicies: number;
}

/** 规范化单条角色授权草稿快照，便于精确计算保存前差异。 */
export interface RoleAuthorizationSnapshot {
  permissionIds: string[];
  dataPolicies: DataPolicy[];
  objectScopes: Record<string, ObjectScope>;
  fieldPolicies: FieldPolicy[];
}

function stablePolicy(policy: DataPolicy): string {
  return JSON.stringify({
    scopeType: policy.scopeType,
    resourceType: policy.resourceType,
    organizationIds: [...policy.organizationIds].sort(),
    rules: policy.rules ?? []
  });
}

function stableObjectScope(scope: ObjectScope): string {
  return JSON.stringify({
    scopeType: scope.scopeType,
    rules: scope.rules ?? []
  });
}

/**
 * 计算角色授权保存前后在功能权限、数据范围、对象默认范围与字段策略上的变更计数。
 * @param before 最近一次从服务端加载的基线快照
 * @param after 当前待保存草稿快照
 */
export function diffRoleAuthorization(
  before: RoleAuthorizationSnapshot,
  after: RoleAuthorizationSnapshot
): RoleAuthorizationDiff {
  const beforePerms = new Set(before.permissionIds);
  const afterPerms = new Set(after.permissionIds);
  let addedPermissions = 0;
  let removedPermissions = 0;
  for (const id of afterPerms) if (!beforePerms.has(id)) addedPermissions++;
  for (const id of beforePerms) if (!afterPerms.has(id)) removedPermissions++;

  const beforePolicies = new Map(before.dataPolicies.map(item => [item.permissionId, stablePolicy(item)]));
  const afterPolicies = new Map(after.dataPolicies.map(item => [item.permissionId, stablePolicy(item)]));
  const policyKeys = new Set([...beforePolicies.keys(), ...afterPolicies.keys()]);
  let changedDataPolicies = 0;
  for (const key of policyKeys) {
    if (beforePolicies.get(key) !== afterPolicies.get(key)) changedDataPolicies++;
  }

  const scopeKeys = new Set([...Object.keys(before.objectScopes), ...Object.keys(after.objectScopes)]);
  let changedObjectScopes = 0;
  for (const key of scopeKeys) {
    const left = before.objectScopes[key];
    const right = after.objectScopes[key];
    if ((left ? stableObjectScope(left) : null) !== (right ? stableObjectScope(right) : null)) {
      changedObjectScopes++;
    }
  }

  const fieldKey = (item: FieldPolicy) => `${item.resource}:${item.field}`;
  const beforeFields = new Map(before.fieldPolicies.map(item => [fieldKey(item), item.mode]));
  const afterFields = new Map(after.fieldPolicies.map(item => [fieldKey(item), item.mode]));
  let addedFieldPolicies = 0;
  let changedFieldPolicies = 0;
  let removedFieldPolicies = 0;
  for (const [key, mode] of afterFields) {
    const prev = beforeFields.get(key);
    if (!prev) addedFieldPolicies++;
    else if (prev !== mode) changedFieldPolicies++;
  }
  for (const key of beforeFields.keys()) {
    if (!afterFields.has(key)) removedFieldPolicies++;
  }

  return {
    addedPermissions,
    removedPermissions,
    changedDataPolicies,
    changedObjectScopes,
    addedFieldPolicies,
    changedFieldPolicies,
    removedFieldPolicies
  };
}

/**
 * 返回与后端 FieldSecurity.sampleMasked 对齐的脱敏预览样例，帮助管理员直观理解脱敏效果。
 * @param kind 字段敏感类型
 */
export function sampleFieldMask(kind: FieldDescriptor["kind"]): string {
  switch (kind) {
    case "EMAIL":
      return "a***@example.com";
    case "PHONE":
      return "138****8000";
    case "PERSON_NAME":
      return "张***";
    case "IDENTIFIER":
      return "****5678";
    case "BANK_ACCOUNT":
      return "****1234";
    case "TEXT":
    case "AMOUNT":
    default:
      return "***";
  }
}

/**
 * 判断组合规则是否命中后端已退役的组织主体、组织/人员来源维度或历史动态参数。
 * 与后端 DataGrantPolicySupport.retiredRule 保持一致，避免前端展示无效选项或静默保存失败。
 */
export function isRetiredRule(rule: DataGrantRule, dimensions: DataDimension[]): boolean {
  if (rule.subjectType === "ORGANIZATION") return true;
  return rule.conditions.some(condition => {
    if (condition.parameter && condition.parameter !== "CURRENT_ACCOUNT") return true;
    const dimension = dimensions.find(item => item.field === condition.field);
    return dimension?.source === "ORGANIZATION" || dimension?.source === "PERSON";
  });
}

/**
 * 过滤掉后端已退役不可保存的组织/人员来源维度与非 CURRENT_ACCOUNT 动态参数，供新建条件选择使用。
 * @param dimensions 业务对象声明的原始维度列表
 */
export function activeConditionDimensions(dimensions: DataDimension[]): DataDimension[] {
  return dimensions
    .filter(dimension => dimension.source !== "ORGANIZATION" && dimension.source !== "PERSON")
    .map(dimension => ({
      ...dimension,
      parameters: dimension.parameters?.filter(param => param === "CURRENT_ACCOUNT")
    }));
}
