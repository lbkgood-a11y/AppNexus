import type { OutdatedWorkflowBinding, WorkflowModel } from "./index";

/** 系统内置审批摘要变量，任何业务单据审批流程均可用。 */
export const BUILTIN_SUMMARY_VARIABLES = ["objectId", "objectType"] as const;

const PLACEHOLDER_PATTERN = /\{\{\s*([^{}\s]+)\s*\}\}/g;

/**
 * 提取模板文本中出现的所有唯一占位变量名（保持首次出现顺序）。
 *
 * @param text 模板标题或正文
 * @returns 去重后的变量名列表
 */
export function extractSummaryPlaceholders(text?: string | null): string[] {
  if (!text) return [];
  const seen = new Set<string>();
  const result: string[] = [];
  for (const match of text.matchAll(PLACEHOLDER_PATTERN)) {
    const name = match[1]?.trim();
    if (name && !seen.has(name)) {
      seen.add(name);
      result.push(name);
    }
  }
  return result;
}

/**
 * 计算当前流程可用的审批摘要变量白名单（系统内置变量 + 目标单据契约声明的摘要业务字段）。
 *
 * @param summaryFields 后端契约返回的业务单据摘要字段列表
 * @returns 去重后的可用变量名列表
 */
export function allowedSummaryVariables(summaryFields?: readonly string[]): string[] {
  const result: string[] = [...BUILTIN_SUMMARY_VARIABLES];
  const seen = new Set<string>(result);
  for (const field of summaryFields ?? []) {
    const name = field.trim();
    if (name && !seen.has(name)) {
      seen.add(name);
      result.push(name);
    }
  }
  return result;
}

/**
 * 核对审批摘要标题与正文中的占位符是否均在目标单据契约白名单内，返回未识别变量名。
 * 仅用于设计期实时防错提示，运行时渲染仍由服务端按最新授权字段与版本规则执行。
 *
 * @param summary 流程草稿中的审批摘要配置
 * @param allowed 当前可用变量白名单
 * @returns 未在白名单内的占位符名称列表（去重）
 */
export function findUnknownSummaryVariables(
  summary: WorkflowModel["approvalSummary"],
  allowed: readonly string[],
): string[] {
  if (!summary) return [];
  const allowSet = new Set(allowed);
  const used = [
    ...extractSummaryPlaceholders(summary.title),
    ...extractSummaryPlaceholders(summary.description),
  ];
  const unknown: string[] = [];
  const seen = new Set<string>();
  for (const name of used) {
    if (!allowSet.has(name) && !seen.has(name)) {
      seen.add(name);
      unknown.push(name);
    }
  }
  return unknown;
}

/**
 * 用安全示例值替换占位符生成实时预览文本，供设计器在保存/发布前直观核对标题、正文与 Markdown 排版。
 *
 * @param summary 审批摘要模板
 * @param options 预览上下文（对象编码及可选自定义示例值）
 * @returns 替换后的标题与正文
 */
export function renderApprovalSummaryPreview(
  summary: WorkflowModel["approvalSummary"],
  options: { objectType?: string; sampleValues?: Record<string, string> } = {},
): { title: string; description: string } {
  const defaults: Record<string, string> = {
    objectId: "0195a000-0000-7000-8000-000000000001",
    objectType: options.objectType?.trim() || "BusinessDocument",
    ...options.sampleValues,
  };
  const replace = (raw?: string | null) =>
    (raw ?? "").replace(PLACEHOLDER_PATTERN, (_, key: string) => {
      const trimmed = key.trim();
      return Object.hasOwn(defaults, trimmed) ? defaults[trimmed] : `[${trimmed}]`;
    });
  return {
    title: replace(summary?.title),
    description: replace(summary?.description),
  };
}

/** 业务配置接口返回的最小绑定快照结构，供筛选停留在旧流程版本的绑定。 */
export interface WorkflowBindingSnapshot {
  id: string;
  name?: string;
  service: string;
  operationCode: string;
  definitionId?: string | null;
  definitionVersion?: number;
}

/**
 * 筛选仍锁定在当前流程旧版本上的业务配置绑定（优先检查已发布绑定，再检查草稿绑定）。
 *
 * @param objectType 业务对象编码
 * @param definitionId 流程定义标识
 * @param latestVersion 最新已发布流程版本号
 * @param configuration 业务配置接口返回的草稿与已发布绑定列表
 * @returns 需要管理员在业务配置中升级版本的绑定清单
 */
export function collectOutdatedWorkflowBindings(
  objectType: string,
  definitionId: string,
  latestVersion: number,
  configuration: {
    bindings?: readonly WorkflowBindingSnapshot[];
    publishedBindings?: readonly WorkflowBindingSnapshot[];
  },
): OutdatedWorkflowBinding[] {
  if (!objectType || !definitionId || latestVersion <= 1) return [];
  const results: OutdatedWorkflowBinding[] = [];
  const seen = new Set<string>();
  const scan = (list: readonly WorkflowBindingSnapshot[] | undefined, published: boolean) => {
    for (const item of list ?? []) {
      if (item.service !== "WORKFLOW" || item.definitionId !== definitionId) continue;
      const version = Number(item.definitionVersion ?? 0);
      if (version <= 0 || version >= latestVersion) continue;
      const dedupeKey = `${item.id}:${version}:${published}`;
      if (seen.has(dedupeKey)) continue;
      seen.add(dedupeKey);
      results.push({
        objectType,
        bindingId: item.id,
        bindingName: item.name?.trim() || item.operationCode,
        operationCode: item.operationCode,
        boundVersion: version,
        latestVersion,
        published,
      });
    }
  };
  scan(configuration.publishedBindings, true);
  // 若已发布配置已全部升级但草稿仍停留在旧版本，也一并提示。
  if (!results.length) {
    scan(configuration.bindings, false);
  }
  return results;
}
