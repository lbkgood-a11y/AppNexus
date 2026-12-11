import type { Binding, CatalogRow, GovernanceTier } from './index';

export type BindingDiffStatus = 'added' | 'removed' | 'modified' | 'unchanged';

/** 单条绑定在草稿与当前生效发布快照间的结构化差异。 */
export interface BindingDiffRow {
  id: string;
  name: string;
  operationCode: string;
  service: string;
  status: BindingDiffStatus;
  draftSummary: string;
  publishedSummary: string;
}

/** 将单条绑定格式化为稳定的只读摘要，不包含业务记录原文。 */
export function summarizeBinding(binding: Binding): string {
  const target = binding.service === 'WORKFLOW'
    ? (binding.definitionId ? `${binding.definitionId} v${binding.definitionVersion}` : '—')
    : binding.service === 'PRINT'
      ? (binding.sceneCode || '—')
      : 'BUSINESS';
  const conditions = binding.conditions.length
    ? binding.conditions.map(c => `${c.field} ${c.operator} ${c.value}`).join(' & ')
    : '*';
  return `${binding.operationCode} · ${binding.service} (${target}) [${conditions}]`;
}

/**
 * 对比当前草稿与最近一次已发布生效的绑定集合。
 * 仅用于发布前差异预览与历史恢复复核，不替代服务端保存与发布校验。
 */
export function diffBindings(draft: Binding[], published: Binding[] = []): BindingDiffRow[] {
  const publishedById = new Map(published.map(item => [item.id, item]));
  const draftById = new Map(draft.map(item => [item.id, item]));
  const rows: BindingDiffRow[] = [];

  for (const item of draft) {
    const previous = publishedById.get(item.id);
    const draftSummary = summarizeBinding(item);
    if (!previous) {
      rows.push({
        id: item.id,
        name: item.name,
        operationCode: item.operationCode,
        service: item.service,
        status: 'added',
        draftSummary,
        publishedSummary: '—'
      });
      continue;
    }
    const publishedSummary = summarizeBinding(previous);
    const same = JSON.stringify(item) === JSON.stringify(previous);
    rows.push({
      id: item.id,
      name: item.name || previous.name,
      operationCode: item.operationCode,
      service: item.service,
      status: same ? 'unchanged' : 'modified',
      draftSummary,
      publishedSummary
    });
  }

  for (const previous of published) {
    if (draftById.has(previous.id)) continue;
    rows.push({
      id: previous.id,
      name: previous.name,
      operationCode: previous.operationCode,
      service: previous.service,
      status: 'removed',
      draftSummary: '—',
      publishedSummary: summarizeBinding(previous)
    });
  }
  return rows;
}

/** 兼容旧后端响应，未返回 governanceTier 时仅按 SYSTEM 分类兜底归类。 */
export function resolveGovernanceTier(row: CatalogRow): GovernanceTier {
  if (row.governanceTier) return row.governanceTier;
  return row.descriptor.category === 'SYSTEM' ? 'SYSTEM_RESOURCE' : 'BASIC_BUSINESS_OBJECT';
}

/** 平台目录列表主分组：将系统与引擎资源与业务领域对象清晰隔离。 */
export function governanceBucket(row: CatalogRow): 'business' | 'system' {
  return resolveGovernanceTier(row) === 'SYSTEM_RESOURCE' ? 'system' : 'business';
}

/** 兼容旧响应判断当前对象是否允许平台向租户开放配置授权。 */
export function isTenantConfigurable(row: CatalogRow | undefined): boolean {
  if (!row) return false;
  if (typeof row.tenantConfigurable === 'boolean') return row.tenantConfigurable;
  return resolveGovernanceTier(row) === 'CONFIGURABLE_BUSINESS_OBJECT';
}
