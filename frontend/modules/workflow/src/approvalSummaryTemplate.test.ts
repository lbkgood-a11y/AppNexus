import { describe, expect, it } from "vitest";
import {
  allowedSummaryVariables,
  collectOutdatedWorkflowBindings,
  extractSummaryPlaceholders,
  findUnknownSummaryVariables,
  renderApprovalSummaryPreview,
} from "./approvalSummaryTemplate";

describe("approvalSummaryTemplate", () => {
  it("提取去重后的占位符并校验未知变量", () => {
    const allowed = allowedSummaryVariables(["noticeNo", "plannedQuantities", "lineDetails"]);
    expect(allowed).toEqual(["objectId", "objectType", "noticeNo", "plannedQuantities", "lineDetails"]);
    expect(extractSummaryPlaceholders("入仓审核 · {{noticeNo}} / {{ noticeNo }} / {{typo}}")).toEqual([
      "noticeNo",
      "typo",
    ]);
    expect(
      findUnknownSummaryVariables(
        {
          title: "入仓审核 · {{noticeNo}}",
          description: "| 数量 | {{plannedQuantities}} |\n{{badField}}\n{{badField}}",
          markdown: true,
        },
        allowed,
      ),
    ).toEqual(["badField"]);
  });

  it("生成安全的实时预览文本，保留自定义字段占位提示", () => {
    const preview = renderApprovalSummaryPreview(
      {
        title: "入仓审核 · {{noticeNo}} ({{objectType}})",
        description: "#### 测试脚本\n单据：{{objectId}} / 备注：{{remark}}",
        markdown: true,
      },
      { objectType: "BulkInboundReceipt" },
    );
    expect(preview.title).toBe("入仓审核 · [noticeNo] (BulkInboundReceipt)");
    expect(preview.description).toContain("#### 测试脚本");
    expect(preview.description).toContain("0195a000-0000-7000-8000-000000000001");
    expect(preview.description).toContain("[remark]");
  });

  it("筛选仍锁定旧流程版本的已发布及草稿业务配置绑定", () => {
    const outdated = collectOutdatedWorkflowBindings("BulkInboundReceipt", "def-1", 4, {
      publishedBindings: [
        { id: "b-1", name: "入仓签发审批", service: "WORKFLOW", operationCode: "issue", definitionId: "def-1", definitionVersion: 3 },
        { id: "b-2", name: "最新绑定", service: "WORKFLOW", operationCode: "close", definitionId: "def-1", definitionVersion: 4 },
        { id: "b-3", name: "其他流程", service: "WORKFLOW", operationCode: "other", definitionId: "def-2", definitionVersion: 1 },
        { id: "b-4", name: "打印绑定", service: "PRINT", operationCode: "print", definitionId: "def-1", definitionVersion: 1 },
      ],
      bindings: [
        { id: "b-1", name: "入仓签发审批", service: "WORKFLOW", operationCode: "issue", definitionId: "def-1", definitionVersion: 3 },
      ],
    });
    expect(outdated).toEqual([
      {
        objectType: "BulkInboundReceipt",
        bindingId: "b-1",
        bindingName: "入仓签发审批",
        operationCode: "issue",
        boundVersion: 3,
        latestVersion: 4,
        published: true,
      },
    ]);

    const draftOnly = collectOutdatedWorkflowBindings("BulkInboundReceipt", "def-1", 4, {
      publishedBindings: [],
      bindings: [
        { id: "b-5", service: "WORKFLOW", operationCode: "issue", definitionId: "def-1", definitionVersion: 2 },
      ],
    });
    expect(draftOnly).toEqual([
      {
        objectType: "BulkInboundReceipt",
        bindingId: "b-5",
        bindingName: "issue",
        operationCode: "issue",
        boundVersion: 2,
        latestVersion: 4,
        published: false,
      },
    ]);
  });
});
