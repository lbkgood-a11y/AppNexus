import { describe, expect, it } from "vitest";
import { emptyModel } from "./index";
import { canonicalWorkflowModel, resolveDesignerStatus } from "./publishState";

describe("流程设计器发布状态判定", () => {
  it("忽略对象属性顺序差异并准确识别审批摘要变更", () => {
    const model = emptyModel();
    model.approvalSummary = { title: "入仓审核", description: "### 备注", markdown: true };
    const reordered = JSON.stringify({
      ...model,
      approvalSummary: { markdown: true, description: "### 备注", title: "入仓审核" },
    });
    expect(canonicalWorkflowModel(model)).toBe(canonicalWorkflowModel(reordered));

    const edited = { ...model, approvalSummary: { ...model.approvalSummary, description: "### 备注\n\n#### 测试脚本" } };
    expect(canonicalWorkflowModel(edited)).not.toBe(canonicalWorkflowModel(reordered));
    expect(canonicalWorkflowModel("{invalid-json")).toBeNull();
  });

  it("区分未保存、新草稿、待发布、有未发布修改与已发布状态", () => {
    expect(resolveDesignerStatus({ dirty: true, revision: 6, publishedVersion: 3, hasUnpublishedChanges: true }))
      .toEqual({ kind: "unsaved", tagType: "warning" });
    expect(resolveDesignerStatus({ dirty: false, revision: -1, publishedVersion: 0, hasUnpublishedChanges: false }))
      .toEqual({ kind: "newDraft", tagType: "info" });
    expect(resolveDesignerStatus({ dirty: false, revision: 1, publishedVersion: 0, hasUnpublishedChanges: true }))
      .toEqual({ kind: "unpublishedDraft", tagType: "warning" });
    expect(resolveDesignerStatus({ dirty: false, revision: 6, publishedVersion: 3, hasUnpublishedChanges: true }))
      .toEqual({ kind: "unpublishedChanges", tagType: "warning" });
    expect(resolveDesignerStatus({ dirty: false, revision: 8, publishedVersion: 4, hasUnpublishedChanges: false }))
      .toEqual({ kind: "published", tagType: "success" });
  });
});
