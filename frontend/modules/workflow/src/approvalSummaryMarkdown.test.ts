import { describe, expect, it } from "vitest";
import { renderApprovalSummary } from "./approvalSummaryMarkdown";

describe("审批摘要 Markdown", () => {
  it("展示标题、格式化段落和多行明细表", () => {
    const output = renderApprovalSummary(
      "## 到货\n\n**明细**\n\n| 序号 | 合同号 |\n| --- | --- |\n| 1 | A&#124;B |\n| 2 | C |",
    );
    expect(output).toContain("<h2>到货</h2>");
    expect(output).toContain("<strong>明细</strong>");
    expect(output).toContain("<td>A|B</td>");
    expect(output).toContain("<td>C</td>");
    expect(output.match(/<tr>/g)).toHaveLength(3);
  });

  it("关闭 HTML、图片和链接并保留来源字段的文字语义", () => {
    const output = renderApprovalSummary(
      '<img src="https://example.invalid/x">\n\n![a](https://example.invalid/x) [b](https://example.invalid) <https://example.invalid>\n\n&#42;&#42;普通文本&#42;&#42;',
    );
    expect(output).toContain("&lt;img");
    expect(output).not.toMatch(/<(?:img|a|strong)\b/);
    expect(output).toContain("**普通文本**");
  });

  it("完整渲染多分组标题、属性表、对齐明细表与备注段落", () => {
    const output = renderApprovalSummary([
      "### 到货计划",
      "",
      "| 项目 | 内容 |",
      "| --- | --- |",
      "| 通知单号 | QA&#45;APPROVAL&#45;006 |",
      "",
      "### 入仓明细",
      "",
      "| # | 计划量 / Quantity | 合同号 / Contract | 备注 / Notes |",
      "| --- | ---: | --- | --- |",
      "| 1 | 24 | QA&#45;CONTRACT&#45;006&#45;01 |  |",
      "",
      "### 收货备注",
      "",
      "四批分车到场。",
    ].join("\n"));
    expect(output.match(/<h3>/g)).toHaveLength(3);
    expect(output.match(/<table>/g)).toHaveLength(2);
    expect(output).toContain('style="text-align:right"');
    expect(output).toContain("<td>QA-CONTRACT-006-01</td>");
    expect(output).toContain("<p>四批分车到场。</p>");
  });
});
