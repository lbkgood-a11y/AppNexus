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

  it("开放组织主体及全部标准动态参数维度并保持安全白名单", () => {
    const dimensions: DataDimension[] = [
      { field: "organizationId", nameZh: "归属组织", nameEn: "Organization", valueType: "UUID", operators: ["EQ"], source: "ORGANIZATION", parameters: ["CURRENT_ORGANIZATION", "CURRENT_ORGANIZATION_SUBTREE"] },
      { field: "createdBy", nameZh: "创建人", nameEn: "Creator", valueType: "UUID", operators: ["EQ"], source: "ACCOUNT", parameters: ["CURRENT_ACCOUNT"] },
      { field: "warehouseId", nameZh: "仓库", nameEn: "Warehouse", valueType: "UUID", operators: ["EQ", "IN"], source: "WAREHOUSE", parameters: ["CURRENT_WAREHOUSE"] }
    ];

    const orgSubjectRule: DataGrantRule = { subjectType: "ORGANIZATION", subjectIds: [], recordIds: [], conditions: [], allRecords: true };
    const orgSubtreeRule: DataGrantRule = { subjectType: "ROLE_MEMBERS", subjectIds: [], recordIds: [], conditions: [{ field: "organizationId", operator: "EQ", values: [], parameter: "CURRENT_ORGANIZATION_SUBTREE" }], allRecords: false };
    const warehouseRule: DataGrantRule = { subjectType: "ROLE_MEMBERS", subjectIds: [], recordIds: [], conditions: [{ field: "warehouseId", operator: "EQ", values: [], parameter: "CURRENT_WAREHOUSE" }], allRecords: false };

    expect(isRetiredRule(orgSubjectRule, dimensions)).toBe(false);
    expect(isRetiredRule(orgSubtreeRule, dimensions)).toBe(false);
    expect(isRetiredRule(warehouseRule, dimensions)).toBe(false);

    const active = activeConditionDimensions(dimensions);
    expect(active.map(d => d.field)).toEqual(["organizationId", "createdBy", "warehouseId"]);
    expect(active[0].parameters).toEqual(["CURRENT_ORGANIZATION", "CURRENT_ORGANIZATION_SUBTREE"]);
    expect(active[2].parameters).toEqual(["CURRENT_WAREHOUSE"]);
  });

  it("返回与后端一致的字段脱敏样例", () => {
    expect(sampleFieldMask("PHONE")).toBe("138****8000");
    expect(sampleFieldMask("EMAIL")).toBe("a***@example.com");
    expect(sampleFieldMask("AMOUNT")).toBe("***");
  });
});
