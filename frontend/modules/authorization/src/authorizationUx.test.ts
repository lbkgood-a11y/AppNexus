import { describe, expect, it } from "vitest";
import { countDiagnosticStatuses, filterDiagnostics, hasSetChanged } from "./authorizationUx";
import type { OperationDiagnosis } from "./index";

const sampleDiagnostics: OperationDiagnosis[] = [
  {
    operation: { id: "Partner.read", nameZh: "查看往来单位", nameEn: "View Partner", pages: [], permissions: ["masterdata.partner:read"], policy: "ANY" },
    status: "FUNCTION_GRANTED",
    permissions: [],
    unchecked: [],
    data: [],
    pages: []
  },
  {
    operation: { id: "Partner.update", nameZh: "修改往来单位", nameEn: "Update Partner", pages: [], permissions: ["masterdata.partner:update"], policy: "ANY" },
    status: "NOT_GRANTED",
    permissions: [],
    unchecked: [],
    data: [],
    pages: []
  },
  {
    operation: { id: "Self.profile", nameZh: "维护个人资料", nameEn: "Edit Profile", pages: [], permissions: [], policy: "SELF" },
    status: "OBJECT_CHECK_REQUIRED",
    permissions: [],
    unchecked: [],
    data: [],
    pages: []
  }
];

describe("授权中心 UX 辅助函数", () => {
  it("集合变更检测忽略顺序与重复项", () => {
    expect(hasSetChanged(["a", "b"], ["b", "a"])).toBe(false);
    expect(hasSetChanged(["a", "a"], ["a"])).toBe(false);
    expect(hasSetChanged(["a", "b"], ["a", "c"])).toBe(true);
    expect(hasSetChanged(["a"], ["a", "b"])).toBe(true);
  });

  it("准确汇总操作诊断各状态数量", () => {
    expect(countDiagnosticStatuses(sampleDiagnostics)).toEqual({
      ALL: 3,
      FUNCTION_GRANTED: 1,
      OBJECT_CHECK_REQUIRED: 1,
      NOT_GRANTED: 1
    });
  });

  it("支持按状态与关键字联合筛选操作诊断", () => {
    expect(filterDiagnostics(sampleDiagnostics, "", "NOT_GRANTED").map(item => item.operation.id)).toEqual(["Partner.update"]);
    expect(filterDiagnostics(sampleDiagnostics, "partner", "ALL").map(item => item.operation.id)).toEqual(["Partner.read", "Partner.update"]);
    expect(filterDiagnostics(sampleDiagnostics, "查看", "FUNCTION_GRANTED").map(item => item.operation.id)).toEqual(["Partner.read"]);
    expect(filterDiagnostics(sampleDiagnostics, "查看", "NOT_GRANTED")).toEqual([]);
  });
});
