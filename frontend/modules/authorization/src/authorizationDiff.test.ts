import { describe, expect, it } from "vitest";
import { activeConditionDimensions, diffRoleAuthorization, isRetiredRule, sampleFieldMask } from "./authorizationDiff";
import type { DataDimension, DataGrantRule } from "./index";

describe("角色授权变更差异与退役规则识别", () => {
  it("准确统计权限、数据范围、对象默认及字段策略的增删改差异", () => {
    const diff = diffRoleAuthorization(
      {
        permissionIds: ["p1", "p2"],
        dataPolicies: [
          { permissionId: "p1", scopeType: "ALL", resourceType: "masterdata.partner", organizationIds: [] }
        ],
        objectScopes: { "masterdata.partner": { scopeType: "ALL" } },
        fieldPolicies: [
          { resource: "masterdata.partner", field: "phone", mode: "READ_ONLY" },
          { resource: "masterdata.partner", field: "email", mode: "MASKED" }
        ]
      },
      {
        permissionIds: ["p2", "p3", "p4"],
        dataPolicies: [
          { permissionId: "p1", scopeType: "RULES", resourceType: "masterdata.partner", organizationIds: [], rules: [] }
        ],
        objectScopes: {},
        fieldPolicies: [
          { resource: "masterdata.partner", field: "phone", mode: "HIDDEN" },
          { resource: "masterdata.partner", field: "bankAccount", mode: "MASKED" }
        ]
      }
    );
    expect(diff).toEqual({
      addedPermissions: 2,
      removedPermissions: 1,
      changedDataPolicies: 1,
      changedObjectScopes: 1,
      addedFieldPolicies: 1,
      changedFieldPolicies: 1,
      removedFieldPolicies: 1
    });
  });

  it("识别已退役的组织主体、组织/人员来源维度及历史动态参数并过滤可选维度", () => {
    const dimensions: DataDimension[] = [
      { field: "organizationId", nameZh: "归属组织", nameEn: "Organization", valueType: "UUID", operators: ["EQ"], source: "ORGANIZATION", parameters: ["CURRENT_ORGANIZATION"] },
      { field: "createdBy", nameZh: "创建人", nameEn: "Creator", valueType: "UUID", operators: ["EQ"], source: "ACCOUNT", parameters: ["CURRENT_ACCOUNT", "CURRENT_PERSON"] },
      { field: "partnerType", nameZh: "客商类型", nameEn: "Partner type", valueType: "TEXT", operators: ["EQ", "IN"], source: "DICTIONARY", dictionary: "partner_type" }
    ];

    const orgSubjectRule: DataGrantRule = { subjectType: "ORGANIZATION", subjectIds: [], recordIds: [], conditions: [], allRecords: true };
    const orgConditionRule: DataGrantRule = { subjectType: "ROLE_MEMBERS", subjectIds: [], recordIds: [], conditions: [{ field: "organizationId", operator: "EQ", values: [] }], allRecords: false };
    const currentAccountRule: DataGrantRule = { subjectType: "ROLE_MEMBERS", subjectIds: [], recordIds: [], conditions: [{ field: "createdBy", operator: "EQ", values: [], parameter: "CURRENT_ACCOUNT" }], allRecords: false };

    expect(isRetiredRule(orgSubjectRule, dimensions)).toBe(true);
    expect(isRetiredRule(orgConditionRule, dimensions)).toBe(true);
    expect(isRetiredRule(currentAccountRule, dimensions)).toBe(false);

    const active = activeConditionDimensions(dimensions);
    expect(active.map(d => d.field)).toEqual(["createdBy", "partnerType"]);
    expect(active[0].parameters).toEqual(["CURRENT_ACCOUNT"]);
  });

  it("返回与后端一致的字段脱敏样例", () => {
    expect(sampleFieldMask("PHONE")).toBe("138****8000");
    expect(sampleFieldMask("EMAIL")).toBe("a***@example.com");
    expect(sampleFieldMask("AMOUNT")).toBe("***");
  });
});
