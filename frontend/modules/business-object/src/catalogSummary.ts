import type {
  CatalogCapability,
  CatalogRow,
  ConfigurableCapability,
  ConfigurationStatus,
  ConfigurationSummary,
  Descriptor,
  GovernanceSummary,
  GovernanceTier
} from './index';
import { governanceBucket, resolveGovernanceTier } from './bindingDiff';

/** 稳定的能力展示顺序，确保平台目录与租户工作台视觉一致。 */
export const CONFIGURABLE_CAPABILITY_ORDER: readonly ConfigurableCapability[] = [
  'WORKFLOW',
  'PRINT',
  'CODING',
  'CREATION',
  'LINK',
  'BUSINESS'
];

export const CATALOG_CAPABILITY_ORDER: readonly CatalogCapability[] = [
  ...CONFIGURABLE_CAPABILITY_ORDER,
  'DATA_ACCESS'
];

/**
 * 读取对象的租户可装配能力编码列表。
 * 优先采用服务端 `ObjectGovernanceRules` 推导的 `capabilities`，兼容旧接口时按声明兜底提取。
 *
 * @param row 目录行投影
 * @return 按固定顺序排列的可装配能力编码
 */
export function resolveCapabilities(row: CatalogRow): ConfigurableCapability[] {
  if (Array.isArray(row.capabilities)) {
    const allowed = new Set<string>(row.capabilities);
    return CONFIGURABLE_CAPABILITY_ORDER.filter(cap => allowed.has(cap));
  }
  const found = new Set<ConfigurableCapability>();
  for (const op of row.descriptor.operations) {
    if (op.interaction.trigger !== 'USER_ACTION') continue;
    for (const cap of op.interaction.capabilities) {
      if (cap.service === 'WORKFLOW' || cap.service === 'PRINT' || cap.service === 'BUSINESS') {
        found.add(cap.service);
      }
    }
  }
  if (row.descriptor.codingFields?.length) found.add('CODING');
  return CONFIGURABLE_CAPABILITY_ORDER.filter(cap => found.has(cap));
}

/**
 * 判断业务对象是否声明了数据行范围、条件维度或字段保护规则。
 * 仅用于平台目录信息提示，不作为租户配置准入条件。
 *
 * @param descriptor 业务对象声明
 * @return true 表示存在数据范围或字段保护元数据
 */
export function hasDataAccessGovernance(descriptor: Descriptor): boolean {
  const domains = [descriptor.dataAccess, descriptor.dataAccess?.otherDomain].filter(Boolean);
  return domains.some(domain =>
    !!domain && (
      Object.keys(domain.operationScopes ?? {}).length > 0
      || (domain.dimensions?.length ?? 0) > 0
      || (domain.resources ?? []).some(res => (res.fields?.length ?? 0) > 0)
    )
  );
}

/**
 * 推导平台目录视角下的全部能力标签（可装配能力 + 数据权限）。
 *
 * @param row 平台目录行
 * @return 有序能力标签数组
 */
export function resolveCatalogCapabilities(row: CatalogRow): CatalogCapability[] {
  const base: CatalogCapability[] = [...resolveCapabilities(row)];
  if (hasDataAccessGovernance(row.descriptor)) base.push('DATA_ACCESS');
  return base;
}

/**
 * 读取平台目录列表行的治理摘要，兼容未返回 `governanceSummary` 的旧响应。
 *
 * @param row 平台目录行
 * @return 授权租户数与页面入口启停计数
 */
export function resolveGovernanceSummary(row: CatalogRow): GovernanceSummary {
  if (row.governanceSummary) return row.governanceSummary;
  const totalEntryCount = row.descriptor.operations.reduce(
    (sum, op) => sum + (op.pageOperation ? 1 : 0) + (op.aliases?.length ?? 0),
    0
  );
  return { grantCount: 0, totalEntryCount, disabledEntryCount: 0 };
}

/**
 * 读取租户工作台列表行的配置摘要，兼容未返回 `configurationSummary` 的旧响应。
 *
 * @param row 租户工作台行
 * @return 当前租户的配置状态与细分计数
 */
export function resolveConfigurationSummary(row: CatalogRow): ConfigurationSummary {
  return row.configurationSummary ?? {
    publishedVersion: 0,
    publishedBindingCount: 0,
    draftBindingCount: 0,
    hasDraftChanges: false,
    encoderCount: 0,
    enabledEncoderCount: 0,
    creationEnabled: false,
    activeOperationPlanCount: 0,
    linkMode: 'OFF',
    status: 'UNCONFIGURED'
  };
}

/**
 * 读取租户工作台列表行的聚合配置状态。
 *
 * @param row 租户工作台行
 * @return UNCONFIGURED / DRAFT_PENDING / CONFIGURED
 */
export function resolveConfigurationStatus(row: CatalogRow): ConfigurationStatus {
  return resolveConfigurationSummary(row).status;
}

/**
 * 将模块技术标识格式化为易懂的业务域名称，未登记的未来模块回退原始标识。
 *
 * @param moduleCode 模块编码（如 bulk-warehousing）
 * @param t i18n 翻译函数
 * @param te i18n 键存在判断函数
 * @return 当前语言下的模块业务名称
 */
export function formatModuleLabel(
  moduleCode: string,
  t: (key: string) => string,
  te: (key: string) => boolean
): string {
  const key = 'businessObject.modules.' + moduleCode;
  return te(key) ? t(key) : moduleCode;
}

/** 平台业务对象目录列表筛选条件。 */
export interface PlatformCatalogFilter {
  bucket: 'business' | 'system' | 'all';
  keyword: string;
  tier?: GovernanceTier;
  module?: string;
  capability?: CatalogCapability;
  category?: Descriptor['category'];
  state?: 'enabled' | 'disabled';
}

/**
 * 按平台治理目录的分组页签与多维筛选条件匹配目录行。
 *
 * @param row 平台目录行
 * @param filter 当前生效筛选条件
 * @param moduleLabel 已本地化的模块展示名称（用于支持中文关键词检索）
 * @return true 表示命中筛选条件
 */
export function matchesPlatformCatalogFilter(
  row: CatalogRow,
  filter: PlatformCatalogFilter,
  moduleLabel: string
): boolean {
  const { descriptor, enabled } = row;
  if (filter.bucket !== 'all' && governanceBucket(row) !== filter.bucket) return false;
  if (filter.tier && resolveGovernanceTier(row) !== filter.tier) return false;
  if (filter.module && descriptor.module !== filter.module) return false;
  if (filter.capability && !resolveCatalogCapabilities(row).includes(filter.capability)) return false;
  if (filter.category && descriptor.category !== filter.category) return false;
  if (filter.state && filter.state !== (enabled ? 'enabled' : 'disabled')) return false;
  const q = filter.keyword.trim().toLowerCase();
  if (!q) return true;
  return [descriptor.objectType, descriptor.nameZh, descriptor.nameEn, descriptor.module, moduleLabel]
    .some(value => value?.toLowerCase().includes(q));
}

/** 租户业务配置工作台列表筛选条件。 */
export interface TenantWorkbenchFilter {
  statusTab: 'all' | ConfigurationStatus;
  keyword: string;
  module?: string;
  capability?: ConfigurableCapability;
  category?: Descriptor['category'];
  state?: 'enabled' | 'disabled';
}

/**
 * 按租户工作台的进度页签与多维筛选条件匹配目录行。
 *
 * @param row 租户目录行
 * @param filter 当前生效筛选条件
 * @param moduleLabel 已本地化的模块展示名称
 * @return true 表示命中筛选条件
 */
export function matchesTenantWorkbenchFilter(
  row: CatalogRow,
  filter: TenantWorkbenchFilter,
  moduleLabel: string
): boolean {
  const { descriptor, enabled } = row;
  if (filter.statusTab !== 'all' && resolveConfigurationStatus(row) !== filter.statusTab) return false;
  if (filter.module && descriptor.module !== filter.module) return false;
  if (filter.capability && !resolveCapabilities(row).includes(filter.capability)) return false;
  if (filter.category && descriptor.category !== filter.category) return false;
  if (filter.state && filter.state !== (enabled ? 'enabled' : 'disabled')) return false;
  const q = filter.keyword.trim().toLowerCase();
  if (!q) return true;
  return [descriptor.objectType, descriptor.nameZh, descriptor.nameEn, descriptor.module, moduleLabel]
    .some(value => value?.toLowerCase().includes(q));
}
