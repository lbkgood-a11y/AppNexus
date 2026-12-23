<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus';
import {
  RecordAuditDetails, type RecordAudit, BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader,
  VxeTable, VxeColumn, AppPagination, FloatingError, InfoHint, isZhLocale, localizedText, setErrorFeedback,
  type ManagementColumn
} from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { canPublishCandidate, checkStatus, groupStatus, summarizeChecks, type CheckStatus } from './readiness';
import { capabilityDirectory, instanceReferences } from './capabilityDirectory';
import { diffBindings } from './bindingDiff';
import {
  CONFIGURABLE_CAPABILITY_ORDER,
  formatModuleLabel,
  matchesTenantWorkbenchFilter,
  resolveCapabilities,
  resolveConfigurationStatus,
  resolveConfigurationSummary
} from './catalogSummary';
import { pageOperations, selectPageOperation, hasPageOperation } from './pageOperation';
import CodingConfiguration from './CodingConfiguration.vue';
import StudioRuntime from './StudioRuntime.vue';
import CreationPlanEditor from './CreationPlanEditor.vue';
import OperationPlanEditor from './OperationPlanEditor.vue';
import RelationCanvas from './RelationCanvas.vue';
import ScenarioPreview from './ScenarioPreview.vue';
import ContractReferenceDialog from './contract/ContractReferenceDialog.vue';
import type {
  Binding, BusinessObjectApi, CatalogRow, ConfigurableCapability, ConfigurationStatus, Descriptor, EncoderRow, PublishedSnapshot
} from './index';
import type { Journey, RelationNode } from './scenario';

/**
 * 租户业务配置与运行保障工作台。
 * 遵循「单一 PageHeader + 紧凑健康摘要条 + 4 个线性顶部页签（配置概览 / 能力与策略配置 / 检查与发布 / 运行追踪）」范式，
 * 取消闪烁侧边栏与重复信息卡片，研发向契约元数据统一收拢至按需 ManagedDialog 弹窗。
 */
const props = defineProps<{
  allowed?: (code: string) => boolean;
  api: BusinessObjectApi;
  errorText: (e: unknown) => string;
}>();
const { t, te, locale } = useI18n();
const route = useRoute();
const router = useRouter();
const workflowUpgradeNotice = ref<{ definitionId: string; targetVersion: number } | null>(null);
const guide = (key: string) => t('businessObject.guide.' + key);
const tr = (key: string) => t('businessObject.journey.' + key);
const statusText = (key: string) => t('businessObject.configSummary.' + key);
const name = (d: Descriptor) => localizedText(locale.value, d.nameZh, d.nameEn);
const moduleName = (code: string) => formatModuleLabel(code, t, te);

const rows = ref<CatalogRow[]>([]);
const loading = ref(false);
const busy = ref(false);
const error = ref('');
const page = ref(1);
const size = ref(20);

const registryOpen = ref(false);
const registrySearch = ref('');
const registryRows = ref<Awaited<ReturnType<BusinessObjectApi['capabilities']>>>([]);
const registryColumns = computed<ManagementColumn[]>(() => [
  { key: 'code', prop: 'code', label: t('businessObject.code'), minWidth: 160 },
  { key: 'name', label: t('businessObject.name'), minWidth: 150 },
  { key: 'owner', prop: 'owner', label: t('businessObject.module'), minWidth: 175 },
  { key: 'version', prop: 'version', label: t('businessObject.contractVersion'), width: 120 },
  { key: 'state', label: t('businessObject.registry.state'), minWidth: 130 },
  { key: 'references', label: t('businessObject.directoryConsumers'), minWidth: 280 }
]);
const registryFiltered = computed(() => registryRows.value.filter(row =>
  [row.code, row.nameZh, row.nameEn, row.owner, ...row.references.flatMap(r => [r.operation, r.contract])]
    .some(value => value.toLowerCase().includes(registrySearch.value.trim().toLowerCase()))
));

const statusTab = ref<'all' | ConfigurationStatus>('all');
const emptyFilters = {
  keyword: '',
  module: undefined as string | undefined,
  capability: undefined as ConfigurableCapability | undefined,
  category: undefined as Descriptor['category'] | undefined,
  state: undefined as 'enabled' | 'disabled' | undefined
};
const searchFilters = ref({ ...emptyFilters });
const appliedFilters = ref({ ...emptyFilters });
const states = ['enabled', 'disabled'] as const;

const statusCounts = computed(() => ({
  all: rows.value.length,
  UNCONFIGURED: rows.value.filter(row => resolveConfigurationStatus(row) === 'UNCONFIGURED').length,
  DRAFT_PENDING: rows.value.filter(row => resolveConfigurationStatus(row) === 'DRAFT_PENDING').length,
  CONFIGURED: rows.value.filter(row => resolveConfigurationStatus(row) === 'CONFIGURED').length
}));
const moduleOptions = computed(() =>
  [...new Set(rows.value.map(row => row.descriptor.module))]
    .map(code => ({ code, label: moduleName(code) }))
    .sort((a, b) => a.label.localeCompare(b.label))
);
const capabilityOptions = computed(() => {
  const present = new Set<ConfigurableCapability>();
  for (const row of rows.value) {
    for (const cap of resolveCapabilities(row)) present.add(cap);
  }
  return CONFIGURABLE_CAPABILITY_ORDER.filter(cap => present.has(cap));
});
const categories = computed(() => [...new Set(rows.value.map(row => row.descriptor.category))].sort());
const filtered = computed(() =>
  rows.value.filter(row => matchesTenantWorkbenchFilter(
    row,
    { statusTab: statusTab.value, ...appliedFilters.value },
    moduleName(row.descriptor.module)
  ))
);
function changeStatusTab(next: string | number) {
  statusTab.value = String(next) as 'all' | ConfigurationStatus;
  page.value = 1;
}
function applyFilters() { appliedFilters.value = { ...searchFilters.value }; page.value = 1; }
function resetFilters() { searchFilters.value = { ...emptyFilters }; applyFilters(); }
const paged = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value));
const columns = computed<ManagementColumn[]>(() => [
  { key: 'state', label: t('businessObject.listView.platformState'), width: 90 },
  { key: 'object', label: t('businessObject.listView.objectColumn'), minWidth: 148 },
  { key: 'objectType', label: t('businessObject.listView.codeVersionColumn'), minWidth: 168 },
  { key: 'capabilities', label: t('businessObject.listView.configurableCapabilityColumn'), minWidth: 184, showOverflow: false },
  { key: 'configStatus', label: t('businessObject.listView.configStatusColumn'), minWidth: 120 },
  { key: 'configDetail', label: t('businessObject.listView.configDetailColumn'), minWidth: 224, showOverflow: false },
  { key: 'module', label: t('businessObject.module'), minWidth: 112 },
  { key: 'category', label: t('businessObject.category'), width: 96 },
  { key: 'operations', label: t('businessObject.operations'), minWidth: 112, fixed: 'right' }
]);

const capabilityTagType = (cap: ConfigurableCapability) => {
  if (cap === 'WORKFLOW' || cap === 'PRINT') return 'primary';
  if (cap === 'CODING' || cap === 'CREATION' || cap === 'LINK') return 'success';
  return 'info';
};
const configStatusTagType = (status: ConfigurationStatus) => {
  if (status === 'CONFIGURED') return 'success';
  if (status === 'DRAFT_PENDING') return 'warning';
  return 'info';
};
function configSummaryLines(row: CatalogRow): { text: string; tone?: 'warning' | 'success' | 'muted' }[] {
  const summary = resolveConfigurationSummary(row);
  const lines: { text: string; tone?: 'warning' | 'success' | 'muted' }[] = [];
  if (summary.publishedVersion > 0) {
    lines.push({
      text: t('businessObject.listView.publishedBindings', { version: summary.publishedVersion, count: summary.publishedBindingCount }),
      tone: 'success'
    });
  }
  if (summary.hasDraftChanges) {
    lines.push({
      text: t('businessObject.listView.draftChanges', { count: summary.draftBindingCount }),
      tone: 'warning'
    });
  }
  if (summary.encoderCount > 0) {
    lines.push({
      text: t('businessObject.listView.encodersSummary', { enabled: summary.enabledEncoderCount, total: summary.encoderCount })
    });
  }
  if (summary.creationEnabled) {
    lines.push({ text: t('businessObject.listView.creationActive') });
  }
  if (summary.activeOperationPlanCount > 0) {
    lines.push({ text: t('businessObject.listView.plansActive', { count: summary.activeOperationPlanCount }) });
  }
  if (summary.linkMode !== 'OFF') {
    lines.push({ text: t('businessObject.listView.linkActive', { mode: tr(summary.linkMode) }) });
  }
  return lines;
}

// 详情状态
const selected = ref<Descriptor>();
/** 只读展示当前授权响应内的审计块，不发起账号查询。 */
const auditDetail = ref<RecordAudit>();
const dialog = ref(false);
const revision = ref(-1);
const published = ref(0);
const bindings = ref<Binding[]>([]);
const publishedBindings = ref<Binding[]>();
const publishedHistory = ref<PublishedSnapshot[]>([]);
const baseline = ref('[]');
const savedFeedback = ref('');

const workflows = ref<Record<string, Awaited<ReturnType<BusinessObjectApi['workflows']>>>>({});
const printScenes = ref<Record<string, Awaited<ReturnType<BusinessObjectApi['scenes']>>>>({});
const checks = ref<Awaited<ReturnType<BusinessObjectApi['readiness']>>>([]);
const encoderRows = ref<EncoderRow[]>([]);
const ruleVersions = ref<Awaited<ReturnType<BusinessObjectApi['codingRuleOptions']>>>([]);
type ReadState = 'loading' | 'loaded' | 'failed' | 'unknown';
const codingState = ref<ReadState>('unknown');
const checkState = ref<ReadState>('unknown');
let codingRequest = 0;
let checkRequest = 0;

// 线性 4 页签 + 可选关系画布覆盖模式
const activeTab = ref<'overview' | 'configure' | 'review' | 'tracking'>('overview');
const task = ref('');
const canvasStep = ref<0 | 1 | 2>(0);
const scene = ref('');
const activeNode = ref('');
const expanded = ref(false);
const contractDialogOpen = ref(false);
const contractDialogTab = ref('operations');
const historyDialogOpen = ref(false);
const draftAudit = ref<RecordAudit>();
const showDiffPanel = ref(false);
const capabilityQuery = ref('');
const codingFocus = ref('');
const codingSection = ref<HTMLElement>();
const focusedCapability = ref<{ operation: string; service: 'WORKFLOW' | 'PRINT'; label: string; bindingIds: Set<string> }>();
const runtimeTarget = ref('');
const planAvailable = ref(false);
const targetCount = ref(0);
const creationDirty = ref(false);
const operationsDirty = ref(false);
const releasing = ref(false);
const receipt = ref<string[]>([]);

const canvas = ref<InstanceType<typeof RelationCanvas>>();
const actionEditor = ref<InstanceType<typeof OperationPlanEditor>>();
const syncEditor = ref<InstanceType<typeof CreationPlanEditor>>();
const runtimeEditor = ref<InstanceType<typeof StudioRuntime>>();

const selectedCatalogRow = computed(() =>
  rows.value.find(row => row.descriptor.objectType === selected.value?.objectType)
);
const objectRelations = computed(() => selectedCatalogRow.value?.relations ?? []);
const bindable = computed(() => (selected.value ? pageOperations(selected.value) : []));
const onlyWorkflow = computed(() =>
  !!bindable.value.length && bindable.value.every(op => op.interaction.capabilities.every(c => c.service === 'WORKFLOW'))
);
const hasCoding = computed(() => !!(selected.value?.codingFields?.length));

// 编排画布支持的模式（不含 coding，保持与原 RelationCanvas 语义一致）
const orchestrationModes = computed(() => [
  ...(bindable.value.length ? [onlyWorkflow.value ? 'workflow' : 'binding'] : []),
  ...(runtimeTarget.value ? ['arrival'] : []),
  ...(planAvailable.value ? (runtimeTarget.value ? ['parallel'] : ['parallel', 'creation']) : [])
]);
// 「能力与策略配置」页签内展示的配置子项（按对象真实能力裁剪）
const configModes = computed(() => [
  ...(bindable.value.length ? [onlyWorkflow.value ? 'workflow' : 'binding'] : []),
  ...(hasCoding.value ? ['coding'] : []),
  ...(runtimeTarget.value ? ['arrival'] : []),
  ...(planAvailable.value ? (runtimeTarget.value ? ['parallel'] : ['parallel', 'creation']) : [])
]);
const currentMode = computed(() => (configModes.value.includes(task.value) ? task.value : configModes.value[0] || ''));
const isBinding = computed(() => ['binding', 'workflow'].includes(currentMode.value));
const canvasOpen = computed(() => canvasStep.value === 1);
const previewOpen = computed(() => canvasStep.value === 2);
const showBindingActions = computed(() =>
  (activeTab.value === 'configure' || canvasOpen.value) && isBinding.value && !previewOpen.value
  && !(canvasOpen.value && expanded.value) && !!selected.value && pageOperations(selected.value).length > 0
);

// 草稿差异与变更检测
const bindingChanged = computed(() => JSON.stringify(bindings.value) !== baseline.value);
const bindingDiffRows = computed(() => diffBindings(bindings.value, publishedBindings.value ?? []));
const changedDiffRows = computed(() => bindingDiffRows.value.filter(row => row.status !== 'unchanged'));
const hasUnsavedWork = computed(() =>
  !!(bindingChanged.value || runtimeEditor.value?.changed || operationsDirty.value || creationDirty.value)
);

// 能力目录与实例状态
const directory = computed(() => capabilityDirectory(rows.value.map(r => r.descriptor)));
const capabilityOperations = computed(() => new Map(
  selected.value?.operations.map(op => [op.operationCode, {
    id: op.operationId, label: localizedText(locale.value, op.nameZh, op.nameEn)
  }])
));
const capabilityRows = computed(() => directory.value
  .filter(item => item.owner === selected.value?.objectType)
  .map(item => ({
    ...item,
    operationName: capabilityOperations.value.get(item.code)?.label,
    serviceName: t('businessObject.guide.capabilityServices.' + item.service),
    consumers: [...new Set(directory.value.filter(other => other.key === item.key)
      .map(other => other.operation + ' @' + other.ownerVersion))],
    instances: capabilityInstances(item)
  }))
);
function capabilityInstances(item: ReturnType<typeof capabilityDirectory>[number]) {
  const lookup = (list: Binding[]) => instanceReferences(
    item, list, encoderRows.value, workflows.value[item.code] ?? [], printScenes.value[item.code] ?? [],
    ruleVersions.value, checks.value.filter(check => ['PASSED', 'FAILED'].includes(checkStatus(check)))
  );
  if (item.service === 'CODING') {
    return lookup([]).map(instance => ({
      ...instance, key: instance.id,
      status: instance.enabled === false ? 'disabled'
        : instance.available === true && selectedCatalogRow.value?.enabled === false ? 'disabled'
        : instance.available === true ? 'effective'
        : instance.available === false ? 'unavailable' : 'unknown'
    }));
  }
  const effective = publishedBindings.value;
  const live = lookup(effective ?? []).map(instance => ({
    ...instance, key: 'published:' + instance.id,
    status: selectedCatalogRow.value?.enabled === false ? 'disabled'
      : instance.available === false || instance.online === false ? 'unavailable' : 'published'
  }));
  const changed = bindings.value.filter(binding => !effective?.some(saved => JSON.stringify(saved) === JSON.stringify(binding)));
  return [...live, ...lookup(changed).map(instance => ({
    ...instance, key: 'draft:' + instance.id, status: effective ? 'draft' : 'unknown'
  }))];
}
const visibleCapabilities = computed(() => {
  const q = capabilityQuery.value.trim().toLowerCase();
  if (!q) return capabilityRows.value;
  return capabilityRows.value.filter(row => [
    row.operation, row.operationName, row.service, row.serviceName, row.contract,
    ...row.consumers, ...row.instances.map(item => item.reference)
  ].some(value => value?.toLowerCase().includes(q)));
});

// 就绪检查（无硬编码对象名）
const readinessRows = computed(() => [...new Set(checks.value.map(check => check.operationCode))].map(operationCode => {
  const operation = selected.value?.operations.find(item => item.operationCode === operationCode);
  const items = checks.value.filter(item => item.operationCode === operationCode);
  const state = (code: string) => groupStatus(items.filter(item => item.code === code));
  return {
    operationCode,
    name: operation ? localizedText(locale.value, operation.nameZh, operation.nameEn) : operationCode,
    enabled: state('TYPE_ENABLED'),
    connected: state('PAGE_RELATION'),
    published: state('PUBLISHED_BINDING'),
    configurable: bindable.value.some(op => op.operationCode === operationCode)
  };
}));
const dependencyChecks = computed(() =>
  checks.value.filter(item => !['TYPE_ENABLED', 'PAGE_RELATION', 'PUBLISHED_BINDING'].includes(item.code))
);
const checkSummary = computed(() => summarizeChecks(checks.value));
const failedChecks = computed(() => checkSummary.value.outstanding);
const checkLabel = computed(() => checkState.value !== 'loaded' ? statusText(checkState.value)
  : !checks.value.length ? statusText('unknown')
  : !checkSummary.value.total ? statusText('noApplicable')
  : t('businessObject.configSummary.result', { passed: checkSummary.value.passed, total: checkSummary.value.total })
);
const failedOperations = computed(() => readinessRows.value
  .filter(row => failedChecks.value.some(check => check.operationCode === row.operationCode))
  .map(row => row.name)
);
const failureSummary = computed(() => {
  const names = failedOperations.value;
  const items = names.slice(0, 3).join(' / ');
  return names.length > 3 ? t('businessObject.configSummary.more', { items, count: names.length }) : items;
});
function checkTone(status: CheckStatus) {
  if (status === 'PASSED') return 'success';
  if (status === 'FAILED') return 'danger';
  return status === 'PENDING_CONFIGURATION' ? 'warning' : 'info';
}
const readinessText = (value: boolean | undefined) =>
  t(value === undefined ? 'businessObject.unchecked' : value ? 'businessObject.checkYes' : 'businessObject.checkNo');

// 概览可配置项清单（仅列出当前对象实际支持的配置模块，一键直达对应配置区块）
const configurationRows = computed(() => {
  const list: { key: string; label: string; state: string; detail: string; mode: string }[] = [];
  const add = (key: string, state: string, detail: string, mode: string) => {
    list.push({ key, label: statusText(key), state, detail, mode });
  };
  const result = (loaded: boolean, failed: unknown, isBusy: boolean) =>
    isBusy ? 'loading' : failed ? 'failed' : loaded ? 'loaded' : 'unknown';

  if (bindable.value.length || bindings.value.length) {
    add('bindings',
      bindingChanged.value ? 'modified' : !bindings.value.length ? 'empty' : 'configured',
      bindings.value.map(b => [b.name || statusText('unnamed'), t('businessObject.services.' + b.service), b.operationId || b.operationCode, b.sceneCode].filter(Boolean).join(' · ')).join(' / '),
      onlyWorkflow.value ? 'workflow' : 'binding');
  }
  if (hasCoding.value) {
    const items = encoderRows.value;
    add('coding',
      codingState.value !== 'loaded' ? codingState.value
        : !items.length ? 'empty' : items.every(r => r.enabled) ? 'enabled' : items.some(r => r.enabled) ? 'partial' : 'disabled',
      items.map(r => r.name + ' · ' + r.field + ' → ' + r.ruleKey + ' v' + r.ruleVersion + ' (' + statusText(r.enabled ? 'enabled' : 'disabled') + ')').join(' / '),
      'coding');
  }
  const runtime = runtimeEditor.value;
  const info = runtime?.overview;
  const runtimeState = result(!!info, runtime?.error, !!runtime?.busy);
  if (info?.fields.length) {
    add('fields', runtimeState === 'loaded' ? 'configured' : runtimeState, info.fields.join('、'), 'arrival');
  }
  if (info?.target) {
    add('arrival', runtimeState !== 'loaded' ? runtimeState : info.mode === 'OFF' ? 'disabled' : 'enabled', info.target + ' · ' + tr(info.mode), 'arrival');
  }
  const editor = actionEditor.value;
  const plans = editor?.overview;
  const planState = result(!!plans, editor?.error, !!editor?.busy);
  if (editor && editor.supported !== false && (planAvailable.value || planState !== 'loaded')) {
    add('parallel',
      planState !== 'loaded' ? planState : !plans?.length ? 'empty' : plans.every(p => p.enabled) ? 'enabled' : plans.some(p => p.enabled) ? 'partial' : 'disabled',
      plans?.map(p => p.trigger + ' · ' + statusText(p.enabled ? 'enabled' : 'disabled') + ' · ' + t('businessObject.configSummary.branches', { count: p.count })).join(' / ') ?? '',
      'parallel');
  }
  if (orchestrationModes.value.includes('creation')) {
    const sync = syncEditor.value;
    const rule = sync?.overview;
    const state = result(!!rule, sync?.error, !!sync?.loading);
    add('creation', state !== 'loaded' ? state : !rule?.target ? 'empty' : rule.enabled ? 'enabled' : 'disabled', rule?.target ?? '', 'creation');
  }
  return list;
});

// 绑定表单辅助
const bindingForms = new Map<string, FormInstance>();
function bindForm(id: string, form: unknown) {
  if (form) bindingForms.set(id, form as FormInstance);
  else bindingForms.delete(id);
}
const bindingRules = computed(() => ({
  name: [{ required: true, whitespace: true, max: 100, message: t('businessObject.required'), trigger: 'blur' }],
  operationId: [{ required: true, message: t('businessObject.selectPageOperation'), trigger: 'change' }],
  definitionId: [{ required: true, message: t('businessObject.required'), trigger: 'change' }]
}));
const operationAction = (d: Descriptor, key: string) => pageOperations(d).find(a => a.operationId === key);
const workflowLabel = (_code: string, w: { id: string; version: number; name: string }) =>
  `${w.name} (${w.id} v${w.version})`;
const operators = (fieldKey: string) =>
  selected.value?.fields.find(f => f.key === fieldKey)?.type === 'NUMBER'
    ? ['EQ', 'NE', 'GT', 'GE', 'LT', 'LE'] : ['EQ', 'NE'];

function addBinding() {
  if (!selected.value) return;
  const operations = pageOperations(selected.value);
  // 若当前按操作能力过滤，新增绑定优先沿用该过滤操作并纳入可见集合，避免新建卡片被过滤隐藏。
  const targetOperation = (focusedCapability.value
    ? operations.find(op => op.operationId === focusedCapability.value?.operation)
    : undefined) ?? operations[0];
  if (!targetOperation) return;
  const supported = targetOperation.interaction.capabilities.map(cap => cap.service as Binding['service']);
  const service = (focusedCapability.value && supported.includes(focusedCapability.value.service as Binding['service'])
    ? (focusedCapability.value.service as Binding['service'])
    : supported[0]) ?? 'BUSINESS';
  const id = crypto.randomUUID();
  bindings.value.push({
    id, name: '', definitionId: null, definitionVersion: 0,
    operationCode: targetOperation.operationCode, service, operationId: targetOperation.operationId,
    sceneCode: null, conditions: []
  });
  if (focusedCapability.value) {
    focusedCapability.value = {
      ...focusedCapability.value,
      bindingIds: new Set([...focusedCapability.value.bindingIds, id])
    };
  }
}
function changeService(b: Binding) {
  if (b.service !== 'WORKFLOW') { b.definitionId = null; b.definitionVersion = 0; }
  if (b.service !== 'PRINT') b.sceneCode = null;
}
function workflowSelect(b: Binding, value: string) {
  const split = value.lastIndexOf(':');
  b.definitionId = value.slice(0, split);
  b.definitionVersion = Number(value.slice(split + 1));
}
async function refreshWorkflowOptions(code: string) {
  if (!selected.value) return;
  workflows.value[code] = await props.api.workflows(selected.value.objectType, code);
}
function createWorkflow(code: string) {
  if (!selected.value) return;
  void router.push({ path: '/workflow/designer', query: { objectType: selected.value.objectType, operationCode: code } });
}

// 历史快照恢复为草稿
async function restoreSnapshotToDraft(snapshot: PublishedSnapshot) {
  if (!snapshot.compatible) return;
  try {
    await ElMessageBox.confirm(
      t('businessObject.boundary.restoreConfirm', { version: snapshot.version }),
      t('businessObject.boundary.restoreDraft'),
      { type: 'warning' }
    );
  } catch { return; }
  bindings.value = JSON.parse(JSON.stringify(snapshot.bindings));
  historyDialogOpen.value = false;
  canvasStep.value = 0;
  activeTab.value = 'configure';
  task.value = onlyWorkflow.value ? 'workflow' : 'binding';
  showDiffPanel.value = true;
  ElMessage.success(t('businessObject.boundary.restoredHint', { version: snapshot.version }));
}

// 并发冲突处理
function isConflictError(cause: unknown): boolean {
  const response = (cause as { response?: { status?: number; data?: { code?: string } } } | null)?.response;
  return response?.status === 409 && response.data?.code === 'BUSINESS_OBJECT_VERSION_CONFLICT';
}
async function handleConflict(cause: unknown) {
  if (!selected.value || !isConflictError(cause)) return false;
  try {
    await ElMessageBox.confirm(t('businessObject.boundary.conflictHint'), t('businessObject.reload'), { type: 'warning' });
    await open(selected.value, true);
    return true;
  } catch { return false; }
}

// 能力跳转与统一线性导航
function hasCodingCapability(row: { operation: string; service: string; field: string }) {
  return row.service === 'CODING' && !!selected.value?.codingFields?.some(field =>
    field.field === row.field && capabilityOperations.value.get(field.operationCode)?.id === row.operation);
}
function canConfigureCapability(row: { operation: string; service: string; contract: string; field: string }) {
  return hasCodingCapability(row) || ((row.service === 'WORKFLOW' || row.service === 'PRINT')
    && bindable.value.some(op => op.operationId === row.operation
      && op.interaction.capabilities.some(cap => cap.service === row.service && cap.reference === row.contract)));
}
async function configureCapability(row: { operation: string; service: string; contract: string; field: string; serviceName: string; operationName?: string }) {
  if (!canConfigureCapability(row)) return;
  canvasStep.value = 0;
  activeTab.value = 'configure';
  if (hasCodingCapability(row)) {
    task.value = 'coding';
    codingFocus.value = row.field;
    await nextTick();
    codingSection.value?.focus({ preventScroll: true });
    codingSection.value?.scrollIntoView({ block: 'start' });
    return;
  }
  if (row.service !== 'WORKFLOW' && row.service !== 'PRINT') return;
  task.value = onlyWorkflow.value ? 'workflow' : 'binding';
  focusedCapability.value = {
    operation: row.operation, service: row.service, label: (row.operationName || row.operation) + ' · ' + row.serviceName,
    bindingIds: new Set(bindings.value.filter(b => b.operationId === row.operation && b.service === row.service).map(b => b.id))
  };
}
function configureOperationBinding(operationCode: string) {
  canvasStep.value = 0;
  activeTab.value = 'configure';
  task.value = onlyWorkflow.value ? 'workflow' : 'binding';
  const op = bindable.value.find(item => item.operationCode === operationCode);
  if (op) {
    focusedCapability.value = {
      operation: op.operationId,
      service: (op.interaction.capabilities[0]?.service as 'WORKFLOW' | 'PRINT') ?? 'WORKFLOW',
      label: localizedText(locale.value, op.nameZh, op.nameEn),
      bindingIds: new Set(bindings.value.filter(b => b.operationCode === operationCode).map(b => b.id))
    };
  }
}
function openMode(mode: string) {
  focusedCapability.value = undefined;
  canvasStep.value = 0;
  activeTab.value = 'configure';
  task.value = mode;
}
function openContractReference(tab?: string) {
  contractDialogTab.value = tab || (selected.value?.fields?.length ? 'model' : 'operations');
  contractDialogOpen.value = true;
}
function taskHint(key: string) {
  if (key === 'workflow' || key === 'binding') {
    if (!bindings.value.length) return guide(onlyWorkflow.value ? 'firstWorkflow' : 'firstBinding');
    return t('businessObject.guide.bound', { count: bindings.value.length, version: published.value });
  }
  if (key === 'coding') return t('businessObject.codingDeclarationHint');
  if (['creation', 'parallel'].includes(key) && !targetCount.value) return guide('needsTarget');
  return guide(key + 'Hint');
}
function editorTab(key: string) {
  if (activeTab.value === 'tracking' && canvasStep.value === 0) return 'governance';
  if ((activeTab.value === 'configure' || canvasOpen.value) && currentMode.value === key) return 'configuration';
  return 'idle';
}
function showPlans(supported: boolean, count: number) { planAvailable.value = supported; targetCount.value = count; }

function navigateToCanvas(key: string) {
  focusedCapability.value = undefined;
  if (key === 'history') { canvasStep.value = 0; activeTab.value = 'tracking'; return; }
  if (key === 'diagnose') { canvasStep.value = 0; activeTab.value = 'review'; return; }
  if (['fields', 'access', 'lifecycle', 'operations'].includes(key)) {
    const map: Record<string, string> = { fields: 'model', access: 'dataAccess', lifecycle: 'lifecycle', operations: 'operations' };
    openContractReference(map[key]);
    return;
  }
  canvasStep.value = 1;
  expanded.value = false;
  scene.value = key;
  activeNode.value = ({ coding: 'code', workflow: 'flow', binding: 'flow', arrival: 'arrival', creation: 'creation', parallel: 'parallel' } as Record<string, string>)[key] ?? 'root';
  canvas.value?.selectLayer(key === 'parallel' ? 'downstream' : 'business');
  if (configModes.value.includes(key)) task.value = key;
}
function goStep(i: number) {
  if (i === 3) { canvasStep.value = 0; expanded.value = false; activeTab.value = 'review'; return; }
  if (i === 0) { canvasStep.value = 0; expanded.value = false; return; }
  if (i === 1) {
    if (previewOpen.value) { canvasStep.value = 1; return; }
    const target = currentMode.value && orchestrationModes.value.includes(currentMode.value)
      ? currentMode.value : (orchestrationModes.value[0] || 'binding');
    navigateToCanvas(target);
    return;
  }
  canvasStep.value = 2;
}
function pickNode(node: RelationNode) {
  const layer = canvas.value?.currentLayer();
  navigateToCanvas(node.scene);
  activeNode.value = node.id;
  if (layer) canvas.value?.selectLayer(layer);
  if (node.index != null) actionEditor.value?.selectBranch(node.index);
}
function connectNode(type: string) {
  if (runtimeTarget.value && type === runtimeTarget.value) {
    navigateToCanvas('arrival'); runtimeEditor.value?.connect(); activeNode.value = 'arrival'; return;
  }
  const editor = actionEditor.value;
  if (!editor || editor.branches.length >= 8 || !editor.targets.some(x => x.type === type)) return;
  navigateToCanvas('parallel'); editor.connect(type); activeNode.value = 'branch' + editor.selected;
}
async function inspectImpact(id: string) {
  if (!id || !actionEditor.value || actionEditor.value.busy) return;
  canvasStep.value = 0;
  activeTab.value = 'tracking';
  await actionEditor.value.inspect(id);
}

const journey = computed<Journey | undefined>(() => {
  const d = selected.value;
  if (!d) return;
  const first = bindings.value[0];
  const flow = first && workflows.value[first.operationCode]?.find(w => w.id === first.definitionId && w.version === first.definitionVersion);
  return {
    descriptor: d, name: name(d), zh: isZhLocale(locale.value), modes: orchestrationModes.value, bindings: bindings.value,
    flowLabel: bindings.value.length > 1 ? t('businessObject.journey.bindings', { count: bindings.value.length })
      : flow ? workflowLabel(first.operationCode, flow) : first?.name ?? '',
    arrival: runtimeEditor.value?.mode ?? 'OFF', arrivalField: runtimeEditor.value?.trigger ?? '', target: runtimeTarget.value,
    relations: objectRelations.value, prerequisites: runtimeEditor.value?.prerequisites,
    nodeNames: actionEditor.value?.nodeNames, preparation: actionEditor.value?.preparation,
    branches: actionEditor.value?.branches ?? [], trigger: actionEditor.value?.trigger ?? 'create',
    invalid: actionEditor.value?.invalid ?? '', synchronous: syncEditor.value?.type ?? '',
    creationValid: syncEditor.value?.valid ?? false, creationMapping: syncEditor.value?.mapping ?? {},
    codeSuffix: syncEditor.value?.codeSuffix ?? '', nameSuffix: syncEditor.value?.nameSuffix ?? ''
  };
});

// 发布队列与审查
const reviewItems = computed(() => {
  const items: { key: string; label: string }[] = [];
  if (bindable.value.length && (!bindings.value.length || bindings.value.some(b =>
    !b.name.trim() || !selected.value || !hasPageOperation(b, selected.value)
    || (b.service === 'WORKFLOW' && !b.definitionId) || (b.service === 'PRINT' && !b.sceneCode)
  ))) items.push({ key: onlyWorkflow.value ? 'workflow' : 'binding', label: tr('unbound') });
  if (operationsDirty.value) items.push({ key: 'parallel', label: actionEditor.value?.invalid || tr('unpublished') });
  if (creationDirty.value) items.push({ key: 'creation', label: syncEditor.value?.valid ? tr('unpublished') : tr('chooseTarget') });
  if (runtimeEditor.value?.mode === 'AUTO' && !runtimeEditor.value.trigger) items.push({ key: 'arrival', label: tr('missingDate') });
  if (bindingChanged.value) items.push({ key: onlyWorkflow.value ? 'workflow' : 'binding', label: t('businessObject.studio.unsaved') });
  return items;
});
const queue = computed(() => {
  const jobs: { label: string; codes: string[]; valid: boolean }[] = [];
  const a = actionEditor.value, c = syncEditor.value, r = runtimeEditor.value;
  if (bindingChanged.value) {
    jobs.push({
      label: guide(onlyWorkflow.value ? 'workflow' : 'binding'),
      codes: ['BusinessObject.save', 'BusinessObject.publish'],
      valid: !!bindings.value.length && !reviewItems.value.some(i => i.label === tr('unbound'))
        && bindings.value.every(b => b.conditions.every(x => x.field && x.value.trim()))
    });
  }
  if (c && creationDirty.value) jobs.push({ label: guide('creation') + ' → ' + c.type, codes: ['BusinessObject.publishCreation'], valid: c.valid && !c.loading });
  if (a && operationsDirty.value) jobs.push({ label: guide('parallel') + ' · ' + a.pending.join(', '), codes: ['BusinessObject.publishOperations'], valid: !a.busy && a.allValid });
  if (r?.changed) jobs.push({ label: guide('arrival') + ' · ' + tr(r.mode) + ' ' + r.trigger, codes: ['BusinessObject.configureStudio'], valid: !r.busy && (r.mode !== 'AUTO' || !!r.trigger) });
  return jobs;
});
const candidateReady = computed(() => checkState.value === 'loaded'
  && canPublishCandidate(checks.value, bindings.value.map(binding => binding.operationCode)));
const readyRelease = computed(() =>
  checkState.value === 'loaded' && (bindingChanged.value ? candidateReady.value : canPublishCandidate(checks.value, [])) &&
  !!queue.value.length && !!props.allowed?.('BusinessObject.release') && !busy.value
  && queue.value.every(j => j.valid && j.codes.every(k => props.allowed?.(k)))
);

// 数据加载与写入
async function run(action: () => Promise<void>) {
  busy.value = true; error.value = '';
  try { await action(); }
  catch (e) {
    if (!(await handleConflict(e))) await setErrorFeedback(error, props.errorText(e));
  } finally { busy.value = false; }
}
async function load() {
  loading.value = true; error.value = '';
  try { rows.value = await props.api.catalog(); }
  catch (e) { await setErrorFeedback(error, props.errorText(e)); }
  finally { loading.value = false; }
}
async function loadRegistry() {
  registryRows.value = [];
  await run(async () => { registryRows.value = await props.api.capabilities(); registryOpen.value = true; });
}
async function followReference(type: string, contract: string) {
  const item = rows.value.find(r => r.descriptor.objectType === type);
  if (!item) return;
  registryOpen.value = false;
  await open(item.descriptor);
  if (dialog.value && selected.value?.objectType === type) {
    activeTab.value = 'overview';
    capabilityQuery.value = contract;
  }
}
async function readChecks(type: string) {
  const token = ++checkRequest;
  checkState.value = 'loading';
  try {
    const result = await props.api.readiness(type);
    if (token === checkRequest && selected.value?.objectType === type) {
      checks.value = result; checkState.value = 'loaded';
    }
  } catch {
    if (token === checkRequest && selected.value?.objectType === type) checkState.value = 'failed';
  }
}
async function readCoding(type: string) {
  const token = ++codingRequest;
  codingState.value = 'loading';
  try {
    const [items, rules] = await Promise.all([props.api.encoders(type), props.api.codingRuleOptions(type)]);
    if (token === codingRequest && selected.value?.objectType === type) {
      encoderRows.value = items; ruleVersions.value = rules; codingState.value = 'loaded';
    }
  } catch {
    if (token === codingRequest && selected.value?.objectType === type) codingState.value = 'failed';
  }
}
function acceptEncoders(type: string, items: EncoderRow[], rules: typeof ruleVersions.value, state: ReadState) {
  if (type !== selected.value?.objectType) return;
  codingRequest++; codingState.value = state; encoderRows.value = items; ruleVersions.value = rules;
}
async function inspectReadiness() {
  if (!selected.value) return;
  await run(() => readChecks(selected.value!.objectType));
}

async function open(d: Descriptor, force = false) {
  if (!force && dialog.value && hasUnsavedWork.value) {
    try { await ElMessageBox.confirm(t('businessObject.studio.discard'), t('businessObject.reload'), { type: 'warning' }); }
    catch { return; }
  }
  if (!dialog.value || selected.value?.objectType !== d.objectType) {
    activeTab.value = 'overview'; canvasStep.value = 0; scene.value = ''; activeNode.value = ''; expanded.value = false;
    receipt.value = []; task.value = ''; runtimeTarget.value = '';
    planAvailable.value = false; targetCount.value = 0; showDiffPanel.value = false;
  }
  codingRequest++; checkRequest++; codingState.value = 'unknown'; checkState.value = 'unknown';
  encoderRows.value = []; ruleVersions.value = []; capabilityQuery.value = ''; focusedCapability.value = undefined;
  codingFocus.value = ''; publishedBindings.value = undefined; publishedHistory.value = [];
  checks.value = []; savedFeedback.value = ''; operationsDirty.value = false; creationDirty.value = false;
  selected.value = d;
  await run(async () => {
    const [config, wfOptions] = await Promise.all([
      props.api.configuration(d.objectType),
      Promise.all(d.operations.filter(a => a.interaction.capabilities.some(c => c.service === 'WORKFLOW'))
        .map(async a => [a.operationCode, await props.api.workflows(d.objectType, a.operationCode)] as const))
    ]);
    draftAudit.value = config.audit; revision.value = config.revision;
    published.value = config.publishedVersion;
    bindings.value = config.bindings;
    publishedBindings.value = config.publishedBindings;
    publishedHistory.value = config.publishedHistory ?? [];
    baseline.value = JSON.stringify(config.bindings);
    workflows.value = Object.fromEntries(wfOptions);
    printScenes.value = Object.fromEntries(await Promise.all(
      d.operations.filter(a => a.interaction.capabilities.some(c => c.service === 'PRINT'))
        .map(async a => [a.operationCode, await props.api.scenes(d.objectType, a.operationCode)] as const)
    ));
    dialog.value = true;
    if (d.codingFields?.length) void readCoding(d.objectType);
    void readChecks(d.objectType);
  });
}

async function save(publishNow = false) {
  if (!selected.value || (publishNow && !candidateReady.value)) return;
  for (const b of bindings.value) {
    const form = bindingForms.get(b.id);
    if (form) {
      try { await form.validate(); } catch { return; }
    }
  }
  await run(async () => {
    const type = selected.value!.objectType;
    await props.api.save(type, revision.value, bindings.value);
    // 保存和单项发布分属两个请求；发布失败后保留已提交的草稿版本，避免重试自冲突。
    revision.value += 1;
    if (publishNow) await props.api.publish(type, revision.value);
    const config = await props.api.configuration(type);
    draftAudit.value = config.audit; revision.value = config.revision;
    published.value = config.publishedVersion;
    bindings.value = config.bindings;
    publishedBindings.value = config.publishedBindings;
    publishedHistory.value = config.publishedHistory ?? [];
    baseline.value = JSON.stringify(config.bindings);
    savedFeedback.value = t(publishNow ? 'businessObject.published' : 'businessObject.saved');
    if (publishNow) workflowUpgradeNotice.value = null;
    ElMessage.success(savedFeedback.value);
    await readChecks(type);
  });
}

async function releaseAll() {
  if (releasing.value || !readyRelease.value) return;
  const object = selected.value, jobs = queue.value;
  releasing.value = true;
  try {
    await ElMessageBox.confirm(jobs.map(j => j.label).join(' → ') + '。 ' + tr('reviewHint'), tr('releaseAll'), { type: 'warning' });
    if (!readyRelease.value || queue.value !== jobs || object !== selected.value || !object || !dialog.value) return;
    receipt.value = [];
    const body = {
      revision: revision.value,
      bindings: bindingChanged.value ? bindings.value : undefined,
      creation: creationDirty.value ? syncEditor.value?.buildRule() : undefined,
      operations: actionEditor.value?.buildPlans() ?? [],
      link: runtimeEditor.value?.changed ? runtimeEditor.value.buildLink() : undefined
    };
    await props.api.release(object.objectType, body);
    if (selected.value !== object || !dialog.value) return;
    receipt.value = jobs.map(job => tr('doneJob') + ' · ' + job.label);
    if (body.bindings) {
      const config = await props.api.configuration(object.objectType);
      draftAudit.value = config.audit; revision.value = config.revision; published.value = config.publishedVersion;
      bindings.value = config.bindings; publishedBindings.value = config.publishedBindings;
      publishedHistory.value = config.publishedHistory ?? []; baseline.value = JSON.stringify(config.bindings);
    }
    if (body.creation) await syncEditor.value?.refresh();
    if (body.operations.length) await actionEditor.value?.refresh();
    if (body.link) await runtimeEditor.value?.refresh();
    await readChecks(object.objectType);
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      receipt.value.push(tr('releaseStopped'));
      if (!(await handleConflict(e))) ElMessage.error(props.errorText(e));
    }
  } finally { releasing.value = false; }
}

async function closeDetail() {
  if (busy.value || releasing.value) return;
  if (hasUnsavedWork.value) {
    try { await ElMessageBox.confirm(t('businessObject.studio.discard'), t('businessObject.studio.back'), { type: 'warning' }); }
    catch { return; }
  }
  dialog.value = false;
  workflowUpgradeNotice.value = null;
  void load();
}

watch([activeTab, isBinding], ([tab, binding]) => {
  if (tab !== 'configure' || !binding) focusedCapability.value = undefined;
});

function onBeforeUnload(event: BeforeUnloadEvent) {
  if (dialog.value && hasUnsavedWork.value) { event.preventDefault(); event.returnValue = ''; }
}
async function applyRouteDeepLink() {
  const objectType = typeof route.query.object === 'string' ? route.query.object.trim() : '';
  if (!objectType) return;
  const item = rows.value.find(r => r.descriptor.objectType === objectType);
  if (!item) return;
  await open(item.descriptor);
  if (!dialog.value || selected.value?.objectType !== objectType) return;
  if (route.query.tab === 'configure') {
    openMode(onlyWorkflow.value ? 'workflow' : 'binding');
  }
  const definitionId = typeof route.query.definitionId === 'string' ? route.query.definitionId.trim() : '';
  const targetVersion = Number(route.query.targetVersion ?? 0);
  workflowUpgradeNotice.value =
    definitionId && Number.isInteger(targetVersion) && targetVersion > 0
      ? { definitionId, targetVersion }
      : null;
}

onMounted(() => {
  void load().then(() => applyRouteDeepLink());
  window.addEventListener('beforeunload', onBeforeUnload);
});
onBeforeUnmount(() => { window.removeEventListener('beforeunload', onBeforeUnload); });
</script>
<template>
  <div class="management-page">
    <BusinessWorkspace v-if="!dialog || !selected" :title="t('businessObject.title')">
      <template v-if="!registryOpen" #navigation>
        <el-tabs :model-value="statusTab" class="catalog-scope-tabs" @tab-change="changeStatusTab">
          <el-tab-pane name="all" :label="`${t('businessObject.listView.statusTabs.all')} (${statusCounts.all})`" />
          <el-tab-pane name="UNCONFIGURED" :label="`${t('businessObject.listView.statusTabs.UNCONFIGURED')} (${statusCounts.UNCONFIGURED})`" />
          <el-tab-pane name="DRAFT_PENDING" :label="`${t('businessObject.listView.statusTabs.DRAFT_PENDING')} (${statusCounts.DRAFT_PENDING})`" />
          <el-tab-pane name="CONFIGURED" :label="`${t('businessObject.listView.statusTabs.CONFIGURED')} (${statusCounts.CONFIGURED})`" />
        </el-tabs>
      </template>
      <template #feedback>
        <FloatingError v-if="error && !dialog" :title="error" scope="error" type="error" :closable="false">
          <el-button v-operation="'BusinessObject.tenantCatalog'" text @click="load">{{t('businessObject.refresh')}}</el-button>
        </FloatingError>
      </template>
      <template #search>
        <div class="management-filter">
          <el-form v-if="registryOpen" inline @submit.prevent>
            <el-form-item :label="t('businessObject.search')">
              <el-input v-model="registrySearch" clearable :placeholder="t('businessObject.directorySearch')" />
            </el-form-item>
            <el-button @click="registryOpen=false;registryRows=[];registrySearch=''">{{t('businessObject.studio.back')}}</el-button>
          </el-form>
          <el-form v-else inline @submit.prevent="applyFilters">
            <el-form-item :label="t('businessObject.search')">
              <el-input v-model="searchFilters.keyword" clearable :placeholder="t('businessObject.listView.searchPlaceholder')" />
            </el-form-item>
            <el-form-item :label="t('businessObject.listView.configurableCapabilityColumn')">
              <el-select v-model="searchFilters.capability" class="object-filter-select" clearable :placeholder="t('businessObject.listView.allCapabilities')">
                <el-option v-for="cap in capabilityOptions" :key="cap" :label="t('businessObject.capabilityTags.' + cap)" :value="cap" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.module')">
              <el-select v-model="searchFilters.module" class="object-filter-select" clearable filterable :placeholder="t('businessObject.listView.allModules')">
                <el-option v-for="item in moduleOptions" :key="item.code" :label="item.label" :value="item.code" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.category')">
              <el-select v-model="searchFilters.category" class="object-filter-select" clearable :placeholder="t('businessObject.allCategories')">
                <el-option v-for="category in categories" :key="category" :label="t('businessObject.categories.' + category)" :value="category" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.listView.platformState')">
              <el-select v-model="searchFilters.state" class="object-filter-select" clearable :placeholder="t('businessObject.allStatuses')">
                <el-option v-for="state in states" :key="state" :label="t('businessObject.' + state)" :value="state" />
              </el-select>
            </el-form-item>
            <div class="management-filter-actions">
              <el-button type="primary" native-type="submit"><AppIcon name="search" :size="16" class="mr-1" />{{t('administration.search')}}</el-button>
              <el-button @click="resetFilters"><AppIcon name="refresh" :size="16" class="mr-1" />{{t('businessObject.reset')}}</el-button>
            </div>
          </el-form>
        </div>
      </template>
      <template #data>
        <ManagementTable v-if="registryOpen" :title="t('businessObject.registry.title')" :rows="registryFiltered"
          :columns="registryColumns" :loading="busy" embedded @refresh="loadRegistry">
          <template #titleHelp><InfoHint :content="t('businessObject.registry.hint')" /></template>
          <template #name="{row}">{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</template>
          <template #state="{row}"><el-tag :type="row.state==='INSTALLED' ? 'info' : 'warning'">{{t('businessObject.registry.' + row.state)}}</el-tag></template>
          <template #references="{row}">
            <el-select v-if="row.references.length" filterable :placeholder="t('businessObject.directoryConsumers')"
              :model-value="undefined" @change="index => followReference(row.references[index].type, row.references[index].contract)">
              <el-option v-for="(ref,index) in row.references" :key="index" :value="index"
                :label="ref.operation + ' @' + ref.version + ' · ' + ref.contract + ' @' + ref.contractVersion" />
            </el-select>
            <span v-else>{{t('businessObject.registry.unbound')}}</span>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')" /></template>
        </ManagementTable>

        <ManagementTable v-else :title="t('businessObject.title')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
          <template #actions>
            <el-button v-operation="'BusinessObject.tenantCapabilities'" :loading="busy" @click="loadRegistry">{{t('businessObject.registry.title')}}</el-button>
          </template>
          <template #titleHelp><InfoHint :content="t('businessObject.boundary.workbenchHint')" /></template>
          <template #state="{row}">
            <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{t(row.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}</el-tag>
          </template>
          <template #object="{row}">
            <el-button link type="primary" class="object-title-link" :disabled="busy" v-operation="'BusinessObject.configuration'" @click="open(row.descriptor)">
              {{name(row.descriptor)}}
            </el-button>
          </template>
          <template #objectType="{row}">
            <span class="object-code-inline">{{row.descriptor.objectType}}</span>
            <span class="object-version-inline">v{{row.descriptor.version}}</span>
          </template>
          <template #capabilities="{row}">
            <div v-if="resolveCapabilities(row).length" class="capability-tag-list">
              <el-tag v-for="cap in resolveCapabilities(row)" :key="cap" size="small" :type="capabilityTagType(cap)">
                {{t('businessObject.capabilityTags.' + cap)}}
              </el-tag>
            </div>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #configStatus="{row}">
            <el-tag class="app-status-tag" :type="configStatusTagType(resolveConfigurationStatus(row))">
              {{t('businessObject.listView.statusLabels.' + resolveConfigurationStatus(row))}}
            </el-tag>
          </template>
          <template #configDetail="{row}">
            <div v-if="configSummaryLines(row).length" class="config-summary-cell">
              <span v-for="(line, idx) in configSummaryLines(row)" :key="idx" class="config-summary-line" :class="line.tone ? 'is-' + line.tone : ''">
                {{line.text}}
              </span>
            </div>
            <span v-else class="cell-muted">{{t('businessObject.listView.emptyConfigHint')}}</span>
          </template>
          <template #module="{row}">
            <span class="domain-module-name">{{moduleName(row.descriptor.module)}}</span>
          </template>
          <template #category="{row}">
            <el-tag size="small" type="info">{{t('businessObject.categories.' + row.descriptor.category)}}</el-tag>
          </template>
          <template #operations="{row}">
            <el-button link type="primary" :disabled="busy" v-operation="'BusinessObject.configuration'" @click="open(row.descriptor)">
              {{t(resolveConfigurationStatus(row) === 'UNCONFIGURED' ? 'businessObject.listView.startConfigure' : 'businessObject.listView.manageConfigure')}}
            </el-button>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')" /></template>
          <template #pagination>
            <AppPagination v-model:current-page="page" v-model:page-size="size" :total="filtered.length"
              layout="total, sizes, prev, pager, next" @size-change="page=1" />
          </template>
        </ManagementTable>
      </template>
    </BusinessWorkspace>

    <TabbedDetailTemplate v-else master-data system-last>
      <template #header>
        <PageHeader :title="name(selected)" always-show-title :back-disabled="busy || releasing" :back-label="t('businessObject.studio.back')" @back="closeDetail">
          <template #actions>
            <el-button :disabled="busy || releasing" @click="openContractReference()">
              <AppIcon name="information" :size="18"/><span>{{t('businessObject.boundary.contractReference')}}</span>
            </el-button>
            <el-button v-if="draftAudit" link type="primary" @click="auditDetail=draftAudit">{{t('recordAudit.view')}}</el-button>
            <el-button v-if="publishedHistory.length" :disabled="busy || releasing" @click="historyDialogOpen=true">
              {{t('businessObject.boundary.historyTitle')}} ({{publishedHistory.length}})
            </el-button>
            <el-button v-if="orchestrationModes.length && !canvasOpen && !previewOpen" :disabled="busy || releasing" @click="goStep(1)">
              {{tr('openBoard')}}
            </el-button>
            <el-button v-if="canvasOpen || previewOpen" :disabled="busy || releasing" @click="goStep(0)">
              {{t('businessObject.boundary.exitCanvas')}}
            </el-button>
            <template v-if="showBindingActions">
              <el-button v-operation="'BusinessObject.save'" :disabled="releasing || !bindings.length" :loading="busy" @click="save()">{{guide('saveDraft')}}</el-button>
              <el-button v-operation="'BusinessObject.publish'" type="primary" :disabled="releasing || !bindings.length || !candidateReady" :loading="busy" @click="save(true)">{{guide('publishBinding')}}</el-button>
            </template>
            <el-button v-if="activeTab==='review' && !canvasOpen && !previewOpen && queue.length" v-operation="'BusinessObject.release'"
              type="primary" :loading="releasing" :disabled="busy || !readyRelease || releasing" @click="releaseAll">
              {{tr('releaseAll')}}
            </el-button>
          </template>
          <template #meta>
            <el-tag effect="plain" class="catalog-object-code">{{selected.objectType}}</el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
            </el-tag>
            <el-tag type="info" :title="t('businessObject.contractVersion')">v{{selected.version}}</el-tag>
            <el-tag v-if="hasUnsavedWork" type="warning">{{tr('unpublished')}}</el-tag>
          </template>
        </PageHeader>
      </template>

      <template #content>
        <ContractReferenceDialog v-model="contractDialogOpen" :descriptor="selected" :relations="objectRelations" :catalog-rows="rows" :initial-tab="contractDialogTab" />
        <ManagedDialog :model-value="!!auditDetail" :title="t('recordAudit.title')" @update:model-value="visible => { if (!visible) auditDetail=undefined }">
          <RecordAuditDetails v-if="auditDetail" :audit="auditDetail" dialog />
        </ManagedDialog>
        <ManagedDialog v-model="historyDialogOpen" :title="t('businessObject.boundary.historyTitle')" width="min(780px, calc(100vw - 32px))">
          <el-alert type="info" :closable="false" :title="t('businessObject.boundary.historyHint')" class="mb-2" />
          <el-empty v-if="!publishedHistory.length" :description="t('businessObject.boundary.noHistory')" :image-size="48" />
          <VxeTable v-else :data="publishedHistory" :min-height="0" border="inner" :column-config="{resizable:true}">
            <VxeColumn :title="t('businessObject.publishedVersion')" width="110">
              <template #default="{row}"><strong>v{{row.version}}</strong></template>
            </VxeColumn>
            <VxeColumn :title="t('businessObject.contractVersion')" width="120">
              <template #default="{row}">v{{row.descriptorVersion}}</template>
            </VxeColumn>
            <VxeColumn :title="t('businessObject.state')" min-width="120">
              <template #default="{row}">
                <el-tag class="app-status-tag" :type="row.compatible ? 'success' : 'warning'">
                  {{t(row.compatible ? 'businessObject.boundary.compatible' : 'businessObject.boundary.incompatible')}}
                </el-tag>
              </template>
            </VxeColumn>
            <VxeColumn :title="t('businessObject.boundary.bindingCount')" width="100" align="right">
              <template #default="{row}">{{row.bindings.length}}</template>
            </VxeColumn>
            <VxeColumn field="createdAt" :title="t('businessObject.boundary.publishedAt')" min-width="170" />
            <VxeColumn :title="t('businessObject.operations')" min-width="220">
              <template #default="{row}">
                <el-button v-if="row.audit" link type="primary" @click="auditDetail=row.audit">{{t('recordAudit.view')}}</el-button>
                <el-button link type="primary" :disabled="!row.compatible || busy" @click="restoreSnapshotToDraft(row)">
                  {{t('businessObject.boundary.restoreDraft')}}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
        </ManagedDialog>

        <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
        <el-alert v-if="savedFeedback" :title="savedFeedback" type="success" :closable="false" />

        <!-- 紧凑配置健康摘要条（替代重复的对象信息大卡片与误导的 0 数据模型卡片） -->
        <el-card shadow="never" class="detail-section workbench-summary-card">
          <dl class="detail-field-grid m-0">
            <div class="detail-readonly-field">
              <dt>{{t('businessObject.studio.revision')}}</dt>
              <dd>{{revision < 0 ? statusText('none') : revision}}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{statusText('bindingVersion')}}</dt>
              <dd>{{published > 0 ? 'v' + published : statusText('unpublished')}}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{guide('readinessTitle')}}</dt>
              <dd class="summary-inline">
                <el-tag class="app-status-tag" :type="failedChecks.length || checkState==='failed' ? 'warning' : checkSummary.total ? 'success' : 'info'">{{checkLabel}}</el-tag>
                <span v-if="checkSummary.excluded" class="muted-note">{{t('businessObject.configSummary.excluded', { count: checkSummary.excluded })}}</span>
              </dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{t('businessObject.boundary.releaseQueue')}}</dt>
              <dd class="summary-inline">
                <el-tag class="app-status-tag" :type="queue.length ? 'warning' : 'info'">{{queue.length}}</el-tag>
                <el-button v-if="queue.length || failedChecks.length" link type="primary" @click="canvasStep=0;activeTab='review'">{{tr('review')}}</el-button>
              </dd>
            </div>
          </dl>
        </el-card>
      </template>

      <template #tabs>
        <div class="workbench-tabs-host" :inert="releasing" v-loading="releasing">
          <!-- 可选可视化画布 / 预演视图 -->
          <div v-if="canvasOpen || previewOpen" class="canvas-workspace">
            <div class="object-studio" :class="{'with-canvas':canvasOpen,'canvas-wide':canvasOpen&&expanded}">
              <RelationCanvas v-if="journey" v-show="canvasOpen" ref="canvas" :targets="actionEditor?.targets ?? []" @connect="connectNode"
                :journey="journey" :active="activeNode" :expanded="expanded" @pick="pickNode" @expand="expanded=!expanded" />
              <ScenarioPreview v-if="journey" v-show="previewOpen" :journey="journey" :scene="scene" />
            </div>
            <div class="wizard-footer">
              <el-button @click="goStep(0)">{{t('businessObject.boundary.exitCanvas')}}</el-button>
              <el-button v-if="previewOpen" @click="goStep(1)">{{tr('back')}}</el-button>
              <el-button v-if="canvasOpen" type="primary" @click="goStep(2)">{{tr('nextSimulation')}}</el-button>
              <el-button v-if="previewOpen" type="primary" @click="goStep(3)">{{tr('nextCheck')}}</el-button>
            </div>
          </div>

          <!-- 线性 4 步顶部一级页签（彻底取消闪烁侧边栏） -->
          <el-tabs v-show="!canvasOpen && !previewOpen" v-model="activeTab" class="detail-primary-tabs">
            <!-- 1. 配置概览 -->
            <el-tab-pane name="overview" :label="t('businessObject.boundary.tabOverview')">
              <div class="tab-section-stack">
                <el-alert v-if="selectedCatalogRow?.enabled===false" :title="t('businessObject.inactiveHint')" type="warning" :closable="false" />
                <el-alert v-if="queue.length" :closable="false" type="warning" :title="statusText('pending') + ' · ' + queue.map(job => job.label).join(' / ')" />
                <el-alert v-if="failedChecks.length" :closable="false" type="warning" :title="statusText('failedItems') + ' · ' + failureSummary" />

                <el-card shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{statusText('details')}} <el-tag type="info">{{configurationRows.length}}</el-tag></h2>
                    </div>
                  </template>
                  <VxeTable :data="configurationRows" :min-height="0" border="inner" :column-config="{resizable:true}">
                    <VxeColumn field="label" :title="t('businessObject.boundary.configModule')" min-width="160" />
                    <VxeColumn :title="t('businessObject.state')" width="130">
                      <template #default="{row}">
                        <el-tag class="app-status-tag" :type="['enabled','configured'].includes(row.state) ? 'success' : ['failed','modified','partial'].includes(row.state) ? 'warning' : 'info'">
                          {{statusText(row.state)}}
                        </el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.boundary.currentSummary')" min-width="260">
                      <template #default="{row}">{{row.detail && !['failed','loading'].includes(row.state) ? row.detail : '—'}}</template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.operations')" width="120">
                      <template #default="{row}">
                        <el-button v-if="configModes.includes(row.mode)" link type="primary" @click="openMode(row.mode)">
                          {{t('businessObject.configureCapability')}}
                        </el-button>
                        <span v-else>—</span>
                      </template>
                    </VxeColumn>
                    <template #empty><el-empty :description="guide('noActions')" :image-size="48" /></template>
                  </VxeTable>
                </el-card>

                <el-card shadow="never" class="detail-section catalog-panel capability-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">
                        {{t('businessObject.capabilityOverview')}}
                        <el-tag type="info">{{visibleCapabilities.length}}</el-tag>
                        <InfoHint :content="t('businessObject.capabilityOverviewHint')" />
                      </h2>
                      <el-input v-if="capabilityRows.length" v-model="capabilityQuery" class="entry-search" clearable
                        :placeholder="guide('capabilitySearch')" :aria-label="guide('capabilitySearch')">
                        <template #prefix><AppIcon name="search" :size="18"/></template>
                      </el-input>
                    </div>
                  </template>
                  <el-empty v-if="!capabilityRows.length" :description="t('businessObject.noConfigurableCapabilities')" :image-size="48" />
                  <VxeTable v-else :data="visibleCapabilities" :min-height="0" border="inner" :column-config="{resizable:true}">
                    <VxeColumn :title="t('businessObject.action')" min-width="190">
                      <template #default="{row}">
                        <strong v-if="row.operationName">{{row.operationName}}</strong>
                        <div class="entry-code">{{row.operation}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.service')" min-width="110">
                      <template #default="{row}">
                        <el-tag size="small">{{row.serviceName}}</el-tag>
                        <div class="entry-code">{{row.service}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.contractReference')" min-width="172">
                      <template #default="{row}">
                        <code>{{row.contract}}</code>
                        <el-tag type="info" size="small" :title="t('businessObject.contractVersion')">v{{row.version}}</el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.directoryInstances')" min-width="225">
                      <template #default="{row}">
                        <div v-for="item in row.instances" :key="item.key">
                          {{item.reference}}
                          <el-tag v-if="row.service==='PRINT'" :type="item.online===false ? 'warning' : 'info'">
                            {{t('businessObject.registry.renderer')}} · {{readinessText(item.online)}}
                          </el-tag>
                          <el-tag v-if="row.service!=='CODING' && item.key.startsWith('published:')" size="small" type="info">
                            {{t('businessObject.publishedVersion')}} · v{{published}}
                          </el-tag>
                          <el-tag class="app-status-tag" size="small" :type="item.status==='effective' || item.status==='published' ? 'success' : item.status==='unavailable' ? 'warning' : 'info'">
                            {{t('businessObject.capabilityBindingState.' + item.status)}}
                          </el-tag>
                        </div>
                        <el-tag v-if="!row.instances.length" class="app-status-tag" size="small" type="info">
                          {{t('businessObject.capabilityBindingState.' + (row.service==='CODING' && codingState!=='loaded' || row.service!=='CODING' && !publishedBindings ? 'unknown' : 'unbound'))}}
                        </el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn v-if="capabilityRows.some(canConfigureCapability)" :title="t('businessObject.operations')" min-width="120">
                      <template #default="{row}">
                        <el-button v-if="canConfigureCapability(row)" link type="primary" @click="configureCapability(row)">{{t('businessObject.configureCapability')}}</el-button>
                        <span v-else>—</span>
                      </template>
                    </VxeColumn>
                    <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48" /></template>
                  </VxeTable>
                </el-card>
              </div>
            </el-tab-pane>

            <!-- 2. 能力与策略配置 -->
            <el-tab-pane name="configure" :label="t('businessObject.boundary.tabConfigure')">
              <div class="tab-section-stack">
                <el-alert
                  v-if="workflowUpgradeNotice"
                  type="info"
                  show-icon
                  :title="t('businessObject.workflowUpgradeNotice', { version: workflowUpgradeNotice.targetVersion })"
                  @close="workflowUpgradeNotice = null"
                />
                <div v-if="configModes.length > 1" class="mode-switch-bar">
                  <el-radio-group :model-value="currentMode" @change="task = String($event)">
                    <el-radio-button v-for="key in configModes" :key="key" :value="key">{{guide(key)}}</el-radio-button>
                  </el-radio-group>
                  <InfoHint v-if="currentMode" :content="taskHint(currentMode)" />
                </div>
                <el-empty v-if="!configModes.length" :description="guide('noActions')" :image-size="48" />

                <!-- 编码规则配置 -->
                <section v-if="hasCoding" v-show="currentMode==='coding'" ref="codingSection" tabindex="-1" :aria-label="t('coding.bindingsTitle')">
                  <KeepAlive>
                    <CodingConfiguration v-if="activeTab==='configure' && currentMode==='coding'" :key="selected.objectType" :descriptor="selected"
                      :focus-field="codingFocus" :api="api" :error-text="errorText" @loaded="acceptEncoders" @clear-focus="codingFocus=''" />
                  </KeepAlive>
                </section>

                <!-- 策略绑定编辑器 -->
                <div v-if="pageOperations(selected).length" v-show="isBinding" class="tab-section-stack">
                  <div class="object-config-toolbar">
                    <el-tag type="info">{{t('businessObject.publishedVersion')}} · {{published > 0 ? 'v' + published : statusText('unpublished')}}</el-tag>
                    <el-tag v-if="focusedCapability" closable @close="focusedCapability=undefined">{{focusedCapability.label}}</el-tag>
                    <el-button v-if="changedDiffRows.length" :disabled="busy" @click="showDiffPanel=!showDiffPanel">
                      {{t('businessObject.boundary.draftDiff')}} ({{changedDiffRows.length}})
                    </el-button>
                    <el-button v-operation="'BusinessObject.configuration'" :disabled="busy" @click="open(selected)">{{t('businessObject.reload')}}</el-button>
                    <el-button :disabled="busy" @click="addBinding">{{t('businessObject.addBinding')}}</el-button>
                  </div>

                  <el-card v-if="showDiffPanel && changedDiffRows.length" shadow="never" class="detail-section catalog-panel">
                    <template #header>
                      <div class="detail-section-heading catalog-heading">
                        <h2 class="detail-section-title">{{t('businessObject.boundary.draftDiff')}}</h2>
                        <el-button text @click="showDiffPanel=false">{{t('businessObject.studio.back')}}</el-button>
                      </div>
                    </template>
                    <VxeTable :data="changedDiffRows" :min-height="0" border="inner" size="small">
                      <VxeColumn :title="t('businessObject.boundary.diffChange')" width="100">
                        <template #default="{row}">
                          <el-tag class="app-status-tag" :type="row.status==='added' ? 'success' : row.status==='removed' ? 'danger' : 'warning'">
                            {{t('businessObject.boundary.diffStatus.' + row.status)}}
                          </el-tag>
                        </template>
                      </VxeColumn>
                      <VxeColumn field="name" :title="t('businessObject.bindingName')" min-width="130" />
                      <VxeColumn field="publishedSummary" :title="t('businessObject.boundary.publishedSnapshot')" min-width="200" />
                      <VxeColumn field="draftSummary" :title="t('businessObject.boundary.draftSnapshot')" min-width="200" />
                    </VxeTable>
                  </el-card>

                  <p v-if="focusedCapability ? !bindings.some(b => focusedCapability?.bindingIds.has(b.id)) : !bindings.length" class="object-empty-note">{{t('businessObject.noBusinessBindings')}}</p>
                  <p v-if="bindings.some(b => b.operationCode && b.service==='WORKFLOW' && !(workflows[b.operationCode]?.length))" class="object-empty-note">{{t('businessObject.noWorkflow')}}</p>

                  <el-form v-for="(b,index) in bindings" v-show="!focusedCapability || focusedCapability.bindingIds.has(b.id)" :key="b.id" :ref="form => bindForm(b.id, form)" :model="b" :rules="bindingRules" label-position="top" class="business-border-label-form detail-field-grid business-object-binding" :disabled="busy">
                    <el-form-item :label="t('businessObject.bindingName')" prop="name"><el-input v-model="b.name" maxlength="100" /></el-form-item>
                    <el-form-item v-if="bindable.length!==1 || !hasPageOperation(b,selected)" :label="t('businessObject.action')" prop="operationId">
                      <el-select :model-value="b.operationId" :placeholder="t('businessObject.selectPageOperation')" filterable @update:model-value="selectPageOperation(b,selected,$event)">
                        <el-option v-for="a in pageOperations(selected)" :key="a.operationId" :value="a.operationId" :label="locale.startsWith('zh') ? a.nameZh : a.nameEn" />
                      </el-select>
                    </el-form-item>
                    <el-form-item v-if="!onlyWorkflow" :label="t('businessObject.service')">
                      <template #label>{{t('businessObject.service')}}<InfoHint v-if="b.service!=='WORKFLOW' && b.service!=='PRINT'" :content="t('businessObject.directHint')" /></template>
                      <el-select v-model="b.service" @change="changeService(b)">
                        <el-option v-for="mode in selected.operations.find(a => a.operationCode===b.operationCode)?.interaction.capabilities.map(c => c.service) || []" :key="mode" :value="mode" :label="t('businessObject.services.' + mode)" />
                      </el-select>
                    </el-form-item>
                    <el-form-item v-if="b.service==='WORKFLOW'" :label="t('businessObject.workflow')" prop="definitionId">
                      <el-select :model-value="b.definitionId ? `${b.definitionId}:${b.definitionVersion}` : undefined" @visible-change="visible => { if (visible) refreshWorkflowOptions(b.operationCode); }" @update:model-value="workflowSelect(b,$event)">
                        <el-option v-for="w in workflows[b.operationCode] || []" :key="`${w.id}:${w.version}`" :value="`${w.id}:${w.version}`" :label="workflowLabel(b.operationCode, w)" />
                      </el-select>
                    </el-form-item>
                    <el-form-item v-else-if="b.service==='PRINT'" :label="t('businessObject.printScene')" required>
                      <el-select v-model="b.sceneCode">
                        <el-option v-for="item in printScenes[b.operationCode] || []" :key="item.code" :value="item.code" :label="item.name + ' · ' + item.code" />
                      </el-select>
                    </el-form-item>
                    <el-collapse v-if="hasPageOperation(b,selected)" class="binding-entry">
                      <el-collapse-item name="entry" :title="guide('technical')">
                        <dl class="binding-operation-info">
                          <div><dt>{{t('businessObject.action')}}</dt><dd>{{selected.objectType}}.{{b.operationCode}}</dd></div>
                          <div><dt>{{t('businessObject.permission')}}</dt><dd>{{operationAction(selected,b.operationId)?.permissionCode}}</dd></div>
                          <div v-if="b.definitionId"><dt>{{t('businessObject.workflow')}}</dt><dd>{{b.definitionId}} · v{{b.definitionVersion}}</dd></div>
                          <div><dt>{{t('businessObject.businessEndpoint')}}</dt><dd>{{operationAction(selected,b.operationId)?.pageOperation?.method}} {{operationAction(selected,b.operationId)?.pageOperation?.apiPath}}</dd></div>
                        </dl>
                      </el-collapse-item>
                    </el-collapse>
                    <div v-for="(c,ci) in b.conditions" :key="ci" class="business-object-condition">
                      <el-select v-model="c.field" :aria-label="t('businessObject.field')" @change="c.operator='EQ'">
                        <el-option v-for="f in selected.fields" :key="f.key" :value="f.key" :label="locale.startsWith('zh') ? f.nameZh : f.nameEn" />
                      </el-select>
                      <el-select v-model="c.operator" :aria-label="t('businessObject.operator')">
                        <el-option v-for="op in operators(c.field)" :key="op" :value="op" :label="t('businessObject.operators.' + op)" />
                      </el-select>
                      <el-input v-model="c.value" :aria-label="t('businessObject.value')" maxlength="200" />
                      <el-button @click="b.conditions.splice(ci,1)">{{t('businessObject.remove')}}</el-button>
                    </div>
                    <div class="binding-actions">
                      <el-button v-if="b.service==='WORKFLOW' && b.operationCode" :disabled="busy" v-operation="'WorkflowDefinition.save'" @click="createWorkflow(b.operationCode)">{{t('businessObject.createWorkflow')}}</el-button>
                      <el-button @click="b.conditions.push({field:'',operator:'EQ',value:''})">{{t('businessObject.addCondition')}}</el-button>
                      <el-button type="danger" plain @click="bindings.splice(index,1)">{{t('businessObject.removeBinding')}}</el-button>
                    </div>
                  </el-form>
                </div>
              </div>
            </el-tab-pane>

            <!-- 3. 检查与发布 -->
            <el-tab-pane name="review" :label="queue.length ? `${tr('review')} (${queue.length})` : tr('review')">
              <div class="tab-section-stack">
                <el-card v-if="queue.length || reviewItems.length || receipt.length" shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{t('businessObject.boundary.releaseQueue')}} <el-tag type="info">{{queue.length}}</el-tag> <InfoHint :content="tr('reviewHint')" /></h2>
                    </div>
                  </template>
                  <div v-for="job in queue" :key="job.codes[0]" class="task-row">
                    <strong>{{job.label}}</strong>
                    <el-tag v-for="code in job.codes" :key="code" :type="allowed?.(code) ? 'success' : 'danger'">{{allowed?.(code) ? '✓' : '×'}} {{code}}</el-tag>
                    <span v-if="!job.valid">{{tr('fixDraft')}}</span>
                  </div>
                  <p v-for="line in receipt" :key="line" class="muted-note">{{line}}</p>
                  <div v-for="item in reviewItems" :key="item.key+item.label" class="task-row">
                    <div>{{guide(item.key)}} · {{item.label}}</div>
                    <el-button link type="primary" @click="openMode(item.key)">{{tr('locate')}}</el-button>
                  </div>
                </el-card>

                <el-card v-if="changedDiffRows.length" shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{t('businessObject.boundary.draftDiff')}} <el-tag type="warning">{{changedDiffRows.length}}</el-tag></h2>
                    </div>
                  </template>
                  <VxeTable :data="changedDiffRows" :min-height="0" border="inner" :column-config="{resizable:true}">
                    <VxeColumn :title="t('businessObject.boundary.diffChange')" width="100">
                      <template #default="{row}">
                        <el-tag class="app-status-tag" :type="row.status==='added' ? 'success' : row.status==='removed' ? 'danger' : 'warning'">
                          {{t('businessObject.boundary.diffStatus.' + row.status)}}
                        </el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn field="name" :title="t('businessObject.bindingName')" min-width="140" />
                    <VxeColumn field="publishedSummary" :title="t('businessObject.boundary.publishedSnapshot')" min-width="220" />
                    <VxeColumn field="draftSummary" :title="t('businessObject.boundary.draftSnapshot')" min-width="220" />
                  </VxeTable>
                </el-card>

                <el-card shadow="never" class="detail-section catalog-panel check-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">
                        {{guide('readinessTitle')}}
                        <el-tag class="app-status-tag" :type="failedChecks.length ? 'warning' : checkSummary.total ? 'success' : 'info'">{{checkLabel}}</el-tag>
                        <el-tag v-if="checkSummary.excluded" class="app-status-tag" type="info">{{t('businessObject.configSummary.excluded', { count: checkSummary.excluded })}}</el-tag>
                      </h2>
                      <el-button v-operation="'BusinessObject.readiness'" type="primary" :loading="busy" @click="inspectReadiness">
                        <AppIcon name="refresh" :size="16"/>{{t('businessObject.checkReadiness')}}
                      </el-button>
                    </div>
                  </template>
                  <VxeTable v-if="checks.length" :min-height="0" :column-config="{resizable:true}" :data="readinessRows" border="inner">
                    <VxeColumn field="name" :title="t('businessObject.businessOperation')" min-width="180" />
                    <VxeColumn v-for="column in [{key:'enabled',label:'platformEnabled'},{key:'connected',label:'pageConnected'},{key:'published',label:'executionPublished'}]" :key="column.key" :title="t('businessObject.' + column.label)" min-width="135">
                      <template #default="{row}">
                        <el-tag class="app-status-tag" :type="checkTone(row[column.key])">{{statusText(row[column.key])}}</el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.operations')" width="110">
                      <template #default="{row}">
                        <el-button v-if="row.configurable && row.published !== 'PASSED'" link type="primary" @click="configureOperationBinding(row.operationCode)">{{tr('locate')}}</el-button>
                        <span v-else>—</span>
                      </template>
                    </VxeColumn>
                  </VxeTable>
                  <el-empty v-else :description="guide('noReadiness')" :image-size="48" />
                </el-card>

                <el-card v-if="dependencyChecks.length" shadow="never" class="detail-section catalog-panel check-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{t('businessObject.dependencyChecks')}} <el-tag type="info">{{dependencyChecks.length}}</el-tag></h2>
                    </div>
                  </template>
                  <VxeTable :min-height="0" :data="dependencyChecks" :column-config="{resizable:true}" border="inner">
                    <VxeColumn field="operationCode" :title="t('businessObject.action')" min-width="130" />
                    <VxeColumn :title="t('businessObject.checkItem')" min-width="160">
                      <template #default="{row}">{{t('businessObject.checks.' + row.code)}}</template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.state')" min-width="150">
                      <template #default="{row}">
                        <el-tag class="app-status-tag" :type="checkTone(checkStatus(row))">{{statusText(checkStatus(row))}}</el-tag>
                        <div v-if="row.category==='LIVE'" class="relation-note">{{t('businessObject.liveHint')}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn field="target" :title="t('businessObject.checkTarget')" min-width="160" />
                  </VxeTable>
                </el-card>
              </div>
            </el-tab-pane>

            <!-- 4. 运行追踪与版本 -->
            <el-tab-pane name="tracking" :label="tr('tracking')">
              <div class="tab-section-stack">
                <el-card shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{t('businessObject.boundary.publishedSnapshot')}} <InfoHint :content="t('businessObject.studio.publishHint')" /></h2>
                      <el-button v-if="publishedHistory.length" @click="historyDialogOpen=true">{{t('businessObject.boundary.historyTitle')}} ({{publishedHistory.length}})</el-button>
                    </div>
                  </template>
                  <VxeTable :data="publishedBindings ?? []" size="small" border="inner" :min-height="0">
                    <VxeColumn field="name" :title="t('businessObject.bindingName')" min-width="150" />
                    <VxeColumn field="operationId" :title="t('businessObject.action')" min-width="180" />
                    <VxeColumn field="service" :title="t('businessObject.service')" min-width="110" />
                    <VxeColumn field="definitionVersion" :title="t('businessObject.contractVersion')" width="110" />
                    <template #empty><el-empty :description="t('businessObject.noBusinessBindings')" :image-size="48" /></template>
                  </VxeTable>
                </el-card>

                <el-card v-if="actionEditor?.impact.length" shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading">
                      <h2 class="detail-section-title">{{t('businessObject.impact.title')}} <InfoHint :content="t('businessObject.impact.hint')" /></h2>
                    </div>
                  </template>
                  <VxeTable :data="actionEditor.impact" border="inner" size="small" :min-height="0">
                    <VxeColumn v-for="key in ['trigger','revision','slot','stage','target','targetVersion','currentVersion']"
                      :key="key" :field="key" :title="t('businessObject.impact.' + key)" min-width="125" />
                    <VxeColumn :title="t('businessObject.state')" min-width="150"><template #default="{row}">
                      <el-tag :type="row.status==='compatible' ? 'info' : 'warning'">{{t('businessObject.impact.' + row.status)}}</el-tag>
                    </template></VxeColumn>
                    <VxeColumn :title="t('businessObject.impact.latest')" min-width="170"><template #default="{row}">
                      <span>{{row.latest?.resultCode ?? '—'}}</span>
                      <el-button v-if="row.latest?.traceId" v-operation="'BusinessObject.traceOperations'" link type="primary"
                        @click="inspectImpact(row.latest.traceId)">{{t('businessObject.parallel.trace')}}</el-button>
                    </template></VxeColumn>
                  </VxeTable>
                </el-card>
              </div>
            </el-tab-pane>
          </el-tabs>

          <!-- 常驻专业编排子编辑器（保持草稿与状态，不随页签卸载） -->
          <OperationPlanEditor ref="actionEditor" :key="'operations-' + selected.objectType" :object="selected" :tab="editorTab('parallel')" :api="api" :error-text="errorText" @available="showPlans" @dirty="operationsDirty=$event" />
          <CreationPlanEditor :summary-visible="activeTab==='overview' && !canvasOpen && !previewOpen && orchestrationModes.includes('creation')" ref="syncEditor" :key="'creation-' + selected.objectType" :object="selected" :tab="editorTab('creation')" :api="api" :error-text="errorText" @dirty="creationDirty=$event" />
          <StudioRuntime ref="runtimeEditor" :key="selected.objectType" :type="selected.objectType" :tab="editorTab('arrival')" :api="api" :error-text="errorText" @available="runtimeTarget=$event" />
        </div>
      </template>
    </TabbedDetailTemplate>
  </div>
</template>
<style scoped>
.workbench-summary-card :deep(.el-card__body){padding:var(--app-content-padding)}
.summary-inline{display:flex;align-items:center;flex-wrap:wrap;gap:8px}
.workbench-tabs-host{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.detail-primary-tabs :deep(.el-tabs__header){margin-bottom:var(--app-section-gap)}
.detail-primary-tabs :deep(.el-tabs__item){height:44px}
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.mode-switch-bar{display:flex;align-items:center;flex-wrap:wrap;gap:var(--app-section-gap)}
.canvas-workspace{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.check-panel,.capability-panel{min-width:0;container-type:inline-size}
.capability-panel :deep(.el-empty){padding:var(--app-content-padding)}
.capability-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.capability-panel code + .el-tag{margin-inline-start:6px}
.catalog-object-code{max-width:100%;height:auto;min-height:var(--el-component-size-small);white-space:normal;overflow-wrap:anywhere}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
.relation-note,.muted-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.object-studio{display:grid;gap:var(--app-section-gap)}
.object-studio.canvas-wide{grid-template-columns:minmax(0,1fr)}
.object-studio.with-canvas:not(.canvas-wide){grid-template-columns:minmax(0,1.25fr) minmax(360px,1fr);align-items:start}
.task-row{display:flex;flex-wrap:wrap;align-items:center;gap:var(--app-section-gap);padding:var(--app-content-padding);border-block-end:1px solid var(--el-border-color-lighter)}
.task-row>div{flex:1 1 260px;min-width:0}
.wizard-footer{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:8px;padding-top:var(--app-content-padding)}
.wizard-footer .el-button{margin:0}
.object-empty-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.object-config-toolbar{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:8px}
.object-config-toolbar > .el-tag:first-child{margin-inline-end:auto}
.object-config-toolbar .el-button{margin:0}
.business-object-binding{padding:var(--app-content-padding);border:1px solid var(--el-border-color-lighter);border-radius:var(--app-card-radius);background:var(--el-bg-color);align-items:start}
.binding-entry,.binding-operation-info,.business-object-binding>.business-object-condition,.binding-actions{grid-column:1/-1}
.binding-operation-info{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px;margin:0;padding:var(--app-content-padding);background:var(--el-fill-color-light);border-radius:var(--el-border-radius-base)}
.binding-operation-info dt{color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.binding-operation-info dd{margin:4px 0 0;color:var(--el-text-color-primary);overflow-wrap:anywhere}
.binding-actions{display:flex;align-items:center;justify-content:flex-end;gap:8px;flex-wrap:wrap;padding-block-start:var(--app-content-padding);border-top:1px solid var(--el-border-color-lighter)}
.binding-actions .el-button{margin:0}
.business-object-condition{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.business-object-condition>*{flex:1;min-width:100px}
.object-filter-select{width:150px;max-width:100%}
.catalog-scope-tabs :deep(.el-tabs__header){margin:0}
.catalog-scope-tabs :deep(.el-tabs__item){height:44px}
.catalog-scope-tabs :deep(.el-tabs__content){display:none}
.object-title-link{padding:0;height:auto;font-weight:600;justify-content:flex-start;text-align:left}
.object-code-inline{font-family:monospace;font-size:var(--el-font-size-small);color:var(--el-text-color-primary)}
.object-version-inline{margin-inline-start:6px;font-size:var(--el-font-size-extra-small);color:var(--el-text-color-secondary)}
.capability-tag-list,.config-summary-cell{display:flex;flex-wrap:wrap;align-items:center;gap:4px 8px;min-width:0;padding-block:2px}
.domain-module-name{font-weight:500;color:var(--el-text-color-primary)}
.config-summary-line{font-size:var(--el-font-size-small);color:var(--el-text-color-regular);line-height:1.4}
.config-summary-line.is-success{color:var(--el-color-success)}
.config-summary-line.is-warning{color:var(--el-color-warning);font-weight:500}
.cell-muted{font-size:var(--el-font-size-small);color:var(--el-text-color-secondary)}
@container(max-width:900px){.object-studio.with-canvas:not(.canvas-wide){grid-template-columns:minmax(0,1fr)}}
@container(max-width:700px){.binding-operation-info{grid-template-columns:minmax(0,1fr);gap:8px}}
@media(max-width:760px){.object-filter-select{width:100%}.object-config-toolbar>.el-button,.binding-actions>.el-button{min-height:44px}}
</style>
