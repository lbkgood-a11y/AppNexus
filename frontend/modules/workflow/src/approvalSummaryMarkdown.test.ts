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
});
