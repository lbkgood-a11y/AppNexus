import MarkdownIt from "markdown-it";

const parser = new MarkdownIt({ html: false, linkify: false })
  .disable(["html_block", "html_inline", "link", "autolink", "image"]);

/** 将服务端审批摘要转换为受限 HTML，保留表格且不打开链接或加载外部资源。 */
export function renderApprovalSummary(source: string): string {
  return parser.render(source);
}
