import { describe, expect, it } from "vitest";
import { agreementStatus, statusTone } from "./index";

describe("agreementStatus 与 statusTone 状态投影", () => {
  it("草稿与审批中状态按正交字段准确推导", () => {
    expect(agreementStatus({ id: "1", status: "DRAFT", pendingAction: "NONE" })).toBe("DRAFT");
    expect(agreementStatus({ id: "1", status: "DRAFT", pendingAction: "CREATE", approvalState: "SUBMITTED" })).toBe("SUBMITTED");
    expect(agreementStatus({ id: "1", status: "DRAFT", pendingAction: "NONE", approvalState: "REJECTED" })).toBe("REJECTED");
    expect(agreementStatus({ id: "1", status: "DRAFT", pendingAction: "NONE", approvalState: "WITHDRAWN" })).toBe("WITHDRAWN");
  });

  it("生效协议的变更草稿、变更审批与终止审批优先展示进行中动作", () => {
    expect(agreementStatus({ id: "1", status: "EFFECTIVE", pendingAction: "NONE", approvalState: "APPROVED" })).toBe("EFFECTIVE");
    expect(agreementStatus({ id: "1", status: "EFFECTIVE", pendingAction: "CHANGE" })).toBe("CHANGE_DRAFT");
    expect(agreementStatus({ id: "1", status: "EFFECTIVE", pendingAction: "CHANGE", approvalState: "SUBMITTED" })).toBe("CHANGE_SUBMITTED");
    expect(agreementStatus({ id: "1", status: "EFFECTIVE", pendingAction: "TERMINATION", approvalState: "SUBMITTED" })).toBe("TERMINATION_SUBMITTED");
    expect(agreementStatus({ id: "1", status: "EXPIRED", pendingAction: "NONE" })).toBe("EXPIRED");
    expect(agreementStatus({ id: "1", status: "TERMINATED", pendingAction: "NONE" })).toBe("TERMINATED");
  });

  it("语义颜色覆盖成功、告警、危险和中性状态", () => {
    expect(statusTone("EFFECTIVE")).toBe("success");
    expect(statusTone("APPROVED")).toBe("success");
    expect(statusTone("TERMINATED")).toBe("danger");
    expect(statusTone("REJECTED")).toBe("danger");
    expect(statusTone("SUBMITTED")).toBe("warning");
    expect(statusTone("CHANGE_DRAFT")).toBe("warning");
    expect(statusTone("CHANGE_SUBMITTED")).toBe("warning");
    expect(statusTone("TERMINATION_SUBMITTED")).toBe("warning");
    expect(statusTone("DRAFT")).toBe("info");
    expect(statusTone("EXPIRED")).toBe("info");
  });
});
