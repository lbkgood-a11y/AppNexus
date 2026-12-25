import type { OperationDiagnosis } from "./index";

/** 诊断视图状态过滤枚举：支持全量及三类业务诊断结果快速聚焦。 */
export type DiagnosticStatusFilter = "ALL" | OperationDiagnosis["status"];

/** 常用授权变更审计原因预设键值，实际展示文案由 i18n 提供，仍允许管理员自由输入。 */
export const REASON_PRESET_KEYS = [
  "onboarding",
  "roleAdjustment",
  "revocation",
  "routineAudit"
] as const;

export type ReasonPresetKey = (typeof REASON_PRESET_KEYS)[number];

/**
 * 比较两个标识集合是否存在成员增减（忽略顺序与重复项），用于避免无变更时的冗余写入。
 * @param before 初始标识集合
 * @param after 编辑后的标识集合
 */
export function hasSetChanged(before: readonly string[], after: readonly string[]): boolean {
  const left = new Set(before);
  const right = new Set(after);
  if (left.size !== right.size) return true;
  for (const id of left) {
    if (!right.has(id)) return true;
  }
  return false;
}

/**
 * 统计各操作诊断状态的数量，用于诊断面板顶部状态筛选器的徽标展示。
 * @param items 当前主体的完整操作诊断列表
 */
export function countDiagnosticStatuses(items: readonly OperationDiagnosis[]): Record<DiagnosticStatusFilter, number> {
  const counts: Record<DiagnosticStatusFilter, number> = {
    ALL: items.length,
    FUNCTION_GRANTED: 0,
    OBJECT_CHECK_REQUIRED: 0,
    NOT_GRANTED: 0
  };
  for (const item of items) {
    counts[item.status] += 1;
  }
  return counts;
}

/**
 * 按状态与关键字筛选操作诊断记录；关键字匹配操作标识、中英文名称及涉及的权限编码。
 * @param items 完整诊断记录
 * @param query 搜索关键词（不区分大小写）
 * @param status 状态筛选条件
 */
export function filterDiagnostics(
  items: readonly OperationDiagnosis[],
  query: string,
  status: DiagnosticStatusFilter
): OperationDiagnosis[] {
  const keyword = query.trim().toLowerCase();
  return items.filter(item => {
    if (status !== "ALL" && item.status !== status) return false;
    if (!keyword) return true;
    return [item.operation.id, item.operation.nameZh, item.operation.nameEn, ...item.operation.permissions]
      .some(value => value.toLowerCase().includes(keyword));
  });
}
