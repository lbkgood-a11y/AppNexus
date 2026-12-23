<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  RecordAuditDetails, type RecordAudit, BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader,
  AppPagination, FloatingError, InfoHint, isZhLocale, localizedText, setErrorFeedback,
  type ManagementColumn
} from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { canPublishCandidate, checkStatus, groupStatus, summarizeChecks } from './readiness';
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
import { pageOperations, hasPageOperation } from './pageOperation';
import CapabilityRegistryTable from './CapabilityRegistryTable.vue';
import CodingConfiguration from './CodingConfiguration.vue';
import StudioRuntime from './StudioRuntime.vue';
import CreationPlanEditor from './CreationPlanEditor.vue';
import OperationPlanEditor from './OperationPlanEditor.vue';
import RelationCanvas from './RelationCanvas.vue';
import ScenarioPreview from './ScenarioPreview.vue';
import ContractReferenceDialog from './contract/ContractReferenceDialog.vue';
import PublishedHistoryDialog from './workbench/PublishedHistoryDialog.vue';
import WorkbenchOverviewTab from './workbench/WorkbenchOverviewTab.vue';
import WorkbenchBindingsEditor from './workbench/WorkbenchBindingsEditor.vue';
import WorkbenchReviewTab from './workbench/WorkbenchReviewTab.vue';
import WorkbenchTrackingTab from './workbench/WorkbenchTrackingTab.vue';
import type {
  Binding, BusinessObjectApi, CatalogRow, ConfigurableCapability, ConfigurationStatus, Descriptor, EncoderRow, PublishedSnapshot
} from './index';
import type { Journey, RelationNode } from './scenario';

/**
 * 租户业务配置与运行保障工作台。
 * 遵循「单一 PageHeader + 紧凑健康摘要条 + 4 个线性顶部页签（配置概览 / 能力与策略配置 / 检查与发布 / 运行追踪）」范式，
 * 各页签视图与策略编辑器拆分至 workbench/* 子组件，研发向契约元数据收拢至按需 ManagedDialog 弹窗。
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

const capabilityTagType = (cap: ConfigurableCapability) =>
  cap === 'WORKFLOW' || cap === 'PRINT' ? 'primary' : cap === 'CODING' || cap === 'CREATION' || cap === 'LINK' ? 'success' : 'info';
const configStatusTagType = (status: ConfigurationStatus) =>
  status === 'CONFIGURED' ? 'success' : status === 'DRAFT_PENDING' ? 'warning' : 'info';

function configSummaryLines(row: CatalogRow): { text: string; tone?: 'warning' | 'success' | 'muted' }[] {
  const summary = resolveConfigurationSummary(row);
  const lines: { text: string; tone?: 'warning' | 'success' | 'muted' }[] = [];
  if (summary.publishedVersion > 0) {
    lines.push({ text: t('businessObject.listView.publishedBindings', { version: summary.publishedVersion, count: summary.publishedBindingCount }), tone: 'success' });
  }
  if (summary.hasDraftChanges) {
    lines.push({ text: t('businessObject.listView.draftChanges', { count: summary.draftBindingCount }), tone: 'warning' });
  }
  if (summary.encoderCount > 0) {
    lines.push({ text: t('businessObject.listView.encodersSummary', { enabled: summary.enabledEncoderCount, total: summary.encoderCount }) });
  }
  if (summary.creationEnabled) lines.push({ text: t('businessObject.listView.creationActive') });
  if (summary.activeOperationPlanCount > 0) lines.push({ text: t('businessObject.listView.plansActive', { count: summary.activeOperationPlanCount }) });
  if (summary.linkMode !== 'OFF') lines.push({ text: t('businessObject.listView.linkActive', { mode: tr(summary.linkMode) }) });
  return lines;
}

// 详情状态
const selected = ref<Descriptor>();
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
const bindingsEditor = ref<InstanceType<typeof WorkbenchBindingsEditor>>();
const actionEditor = ref<InstanceType<typeof OperationPlanEditor>>();
const syncEditor = ref<InstanceType<typeof CreationPlanEditor>>();
const runtimeEditor = ref<InstanceType<typeof StudioRuntime>>();

const selectedCatalogRow = computed(() => rows.value.find(row => row.descriptor.objectType === selected.value?.objectType));
const objectRelations = computed(() => selectedCatalogRow.value?.relations ?? []);
const bindable = computed(() => (selected.value ? pageOperations(selected.value) : []));
const onlyWorkflow = computed(() =>
  !!bindable.value.length && bindable.value.every(op => op.interaction.capabilities.every(c => c.service === 'WORKFLOW'))
);
const hasCoding = computed(() => !!(selected.value?.codingFields?.length));

const orchestrationModes = computed(() => [
  ...(bindable.value.length ? [onlyWorkflow.value ? 'workflow' : 'binding'] : []),
  ...(runtimeTarget.value ? ['arrival'] : []),
  ...(planAvailable.value ? (runtimeTarget.value ? ['parallel'] : ['parallel', 'creation']) : [])
]);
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

const bindingChanged = computed(() => JSON.stringify(bindings.value) !== baseline.value);
const bindingDiffRows = computed(() => diffBindings(bindings.value, publishedBindings.value ?? []));
const changedDiffRows = computed(() => bindingDiffRows.value.filter(row => row.status !== 'unchanged'));
const hasUnsavedWork = computed(() =>
  !!(bindingChanged.value || runtimeEditor.value?.changed || operationsDirty.value || creationDirty.value)
);

const directory = computed(() => capabilityDirectory(rows.value.map(r => r.descriptor)));
const capabilityOperations = computed(() => new Map(
  selected.value?.operations.map(op => [op.operationCode, { id: op.operationId, label: localizedText(locale.value, op.nameZh, op.nameEn) }])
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
const dependencyChecks = computed(() => checks.value.filter(item => !['TYPE_ENABLED', 'PAGE_RELATION', 'PUBLISHED_BINDING'].includes(item.code)));
const checkSummary = computed(() => summarizeChecks(checks.value));
const failedChecks = computed(() => checkSummary.value.outstanding);
const checkLabel = computed(() => checkState.value !== 'loaded' ? statusText(checkState.value)
  : !checks.value.length ? statusText('unknown')
  : !checkSummary.value.total ? statusText('noApplicable')
  : t('businessObject.configSummary.result', { passed: checkSummary.value.passed, total: checkSummary.value.total })
);
const failureSummary = computed(() => {
  const names = readinessRows.value.filter(row => failedChecks.value.some(check => check.operationCode === row.operationCode)).map(row => row.name);
  const items = names.slice(0, 3).join(' / ');
  return names.length > 3 ? t('businessObject.configSummary.more', { items, count: names.length }) : items;
});

const configurationRows = computed(() => {
  const list: { key: string; label: string; state: string; detail: string; mode: string }[] = [];
  const add = (key: string, state: string, detail: string, mode: string) => { list.push({ key, label: statusText(key), state, detail, mode }); };
  const result = (loaded: boolean, failed: unknown, isBusy: boolean) => isBusy ? 'loading' : failed ? 'failed' : loaded ? 'loaded' : 'unknown';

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
  if (info?.fields.length) add('fields', runtimeState === 'loaded' ? 'configured' : runtimeState, info.fields.join('、'), 'arrival');
  if (info?.target) add('arrival', runtimeState !== 'loaded' ? runtimeState : info.mode === 'OFF' ? 'disabled' : 'enabled', info.target + ' · ' + tr(info.mode), 'arrival');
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

function addBinding() {
  if (!selected.value) return;
  const operations = pageOperations(selected.value);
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
    focusedCapability.value = { ...focusedCapability.value, bindingIds: new Set([...focusedCapability.value.bindingIds, id]) };
  }
}
async function refreshWorkflowOptions(code: string) {
  if (!selected.value) return;
  workflows.value[code] = await props.api.workflows(selected.value.objectType, code);
}
function createWorkflow(code: string) {
  if (!selected.value) return;
  void router.push({ path: '/workflow/designer', query: { objectType: selected.value.objectType, operationCode: code } });
}

async function restoreSnapshotToDraft(snapshot: PublishedSnapshot) {
  if (!snapshot.compatible) return;
  try {
    await ElMessageBox.confirm(t('businessObject.boundary.restoreConfirm', { version: snapshot.version }), t('businessObject.boundary.restoreDraft'), { type: 'warning' });
  } catch { return; }
  bindings.value = JSON.parse(JSON.stringify(snapshot.bindings));
  historyDialogOpen.value = false;
  canvasStep.value = 0;
  activeTab.value = 'configure';
  task.value = onlyWorkflow.value ? 'workflow' : 'binding';
  showDiffPanel.value = true;
  ElMessage.success(t('businessObject.boundary.restoredHint', { version: snapshot.version }));
}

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

const workflowLabel = (w: { id: string; version: number; name: string }) => `${w.name} (${w.id} v${w.version})`;
const journey = computed<Journey | undefined>(() => {
  const d = selected.value;
  if (!d) return;
  const first = bindings.value[0];
  const flow = first && workflows.value[first.operationCode]?.find(w => w.id === first.definitionId && w.version === first.definitionVersion);
  return {
    descriptor: d, name: name(d), zh: isZhLocale(locale.value), modes: orchestrationModes.value, bindings: bindings.value,
    flowLabel: bindings.value.length > 1 ? t('businessObject.journey.bindings', { count: bindings.value.length })
      : flow ? workflowLabel(flow) : first?.name ?? '',
    arrival: runtimeEditor.value?.mode ?? 'OFF', arrivalField: runtimeEditor.value?.trigger ?? '', target: runtimeTarget.value,
    relations: objectRelations.value, prerequisites: runtimeEditor.value?.prerequisites,
    nodeNames: actionEditor.value?.nodeNames, preparation: actionEditor.value?.preparation,
    branches: actionEditor.value?.branches ?? [], trigger: actionEditor.value?.trigger ?? 'create',
    invalid: actionEditor.value?.invalid ?? '', synchronous: syncEditor.value?.type ?? '',
    creationValid: syncEditor.value?.valid ?? false, creationMapping: syncEditor.value?.mapping ?? {},
    codeSuffix: syncEditor.value?.codeSuffix ?? '', nameSuffix: syncEditor.value?.nameSuffix ?? ''
  };
});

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

async function run(action: () => Promise<void>) {
  busy.value = true; error.value = '';
  try { await action(); }
  catch (e) { if (!(await handleConflict(e))) await setErrorFeedback(error, props.errorText(e)); }
  finally { busy.value = false; }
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
async function followReference(refItem: { type: string; contract: string }) {
  const item = rows.value.find(r => r.descriptor.objectType === refItem.type);
  if (!item) return;
  registryOpen.value = false;
  await open(item.descriptor);
  if (dialog.value && selected.value?.objectType === refItem.type) {
    activeTab.value = 'overview';
    capabilityQuery.value = refItem.contract;
  }
}
async function readChecks(type: string) {
  const token = ++checkRequest;
  checkState.value = 'loading';
  try {
    const result = await props.api.readiness(type);
    if (token === checkRequest && selected.value?.objectType === type) { checks.value = result; checkState.value = 'loaded'; }
  } catch {
    if (token === checkRequest && selected.value?.objectType === type) checkState.value = 'failed';
  }
}
async function readCoding(type: string) {
  const token = ++codingRequest;
  codingState.value = 'loading';
  try {
    const [items, rules] = await Promise.all([props.api.encoders(type), props.api.codingRuleOptions(type)]);
    if (token === codingRequest && selected.value?.objectType === type) { encoderRows.value = items; ruleVersions.value = rules; codingState.value = 'loaded'; }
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
    draftAudit.value = config.audit; revision.value = config.revision; published.value = config.publishedVersion;
    bindings.value = config.bindings; publishedBindings.value = config.publishedBindings;
    publishedHistory.value = config.publishedHistory ?? []; baseline.value = JSON.stringify(config.bindings);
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
  if (bindingsEditor.value && !(await bindingsEditor.value.validateAll())) return;
  await run(async () => {
    const type = selected.value!.objectType;
    await props.api.save(type, revision.value, bindings.value);
    revision.value += 1;
    if (publishNow) await props.api.publish(type, revision.value);
    const config = await props.api.configuration(type);
    draftAudit.value = config.audit; revision.value = config.revision; published.value = config.publishedVersion;
    bindings.value = config.bindings; publishedBindings.value = config.publishedBindings;
    publishedHistory.value = config.publishedHistory ?? []; baseline.value = JSON.stringify(config.bindings);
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
  if (route.query.tab === 'configure') openMode(onlyWorkflow.value ? 'workflow' : 'binding');
  const definitionId = typeof route.query.definitionId === 'string' ? route.query.definitionId.trim() : '';
  const targetVersion = Number(route.query.targetVersion ?? 0);
  workflowUpgradeNotice.value = definitionId && Number.isInteger(targetVersion) && targetVersion > 0
    ? { definitionId, targetVersion } : null;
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
          <el-button v-operation="'BusinessObject.tenantCatalog'" text @click="load">{{ t('businessObject.refresh') }}</el-button>
        </FloatingError>
      </template>
      <template #search>
        <div class="management-filter">
          <el-form v-if="registryOpen" inline @submit.prevent>
            <el-form-item :label="t('businessObject.search')">
              <el-input v-model="registrySearch" clearable :placeholder="t('businessObject.directorySearch')" />
            </el-form-item>
            <el-button @click="registryOpen = false; registryRows = []; registrySearch = ''">{{ t('businessObject.studio.back') }}</el-button>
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
              <el-button type="primary" native-type="submit"><AppIcon name="search" :size="16" class="mr-1" />{{ t('administration.search') }}</el-button>
              <el-button @click="resetFilters"><AppIcon name="refresh" :size="16" class="mr-1" />{{ t('businessObject.reset') }}</el-button>
            </div>
          </el-form>
        </div>
      </template>
      <template #data>
        <CapabilityRegistryTable
          v-if="registryOpen"
          :rows="registryRows"
          :search="registrySearch"
          :busy="busy"
          @refresh="loadRegistry"
          @follow="followReference"
        />

        <ManagementTable v-else :title="t('businessObject.title')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
          <template #actions>
            <el-button v-operation="'BusinessObject.tenantCapabilities'" :loading="busy" @click="loadRegistry">{{ t('businessObject.registry.title') }}</el-button>
          </template>
          <template #titleHelp><InfoHint :content="t('businessObject.boundary.workbenchHint')" /></template>
          <template #state="{ row }">
            <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{ t(row.enabled ? 'businessObject.enabled' : 'businessObject.disabled') }}</el-tag>
          </template>
          <template #object="{ row }">
            <el-button link type="primary" class="object-title-link" :disabled="busy" v-operation="'BusinessObject.configuration'" @click="open(row.descriptor)">
              {{ name(row.descriptor) }}
            </el-button>
          </template>
          <template #objectType="{ row }">
            <span class="object-code-inline">{{ row.descriptor.objectType }}</span>
            <span class="object-version-inline">v{{ row.descriptor.version }}</span>
          </template>
          <template #capabilities="{ row }">
            <div v-if="resolveCapabilities(row).length" class="capability-tag-list">
              <el-tag v-for="cap in resolveCapabilities(row)" :key="cap" size="small" :type="capabilityTagType(cap)">
                {{ t('businessObject.capabilityTags.' + cap) }}
              </el-tag>
            </div>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #configStatus="{ row }">
            <el-tag class="app-status-tag" :type="configStatusTagType(resolveConfigurationStatus(row))">
              {{ t('businessObject.listView.statusLabels.' + resolveConfigurationStatus(row)) }}
            </el-tag>
          </template>
          <template #configDetail="{ row }">
            <div v-if="configSummaryLines(row).length" class="config-summary-cell">
              <span v-for="(line, idx) in configSummaryLines(row)" :key="idx" class="config-summary-line" :class="line.tone ? 'is-' + line.tone : ''">
                {{ line.text }}
              </span>
            </div>
            <span v-else class="cell-muted">{{ t('businessObject.listView.emptyConfigHint') }}</span>
          </template>
          <template #module="{ row }"><span class="domain-module-name">{{ moduleName(row.descriptor.module) }}</span></template>
          <template #category="{ row }">
            <el-tag size="small" type="info">{{ t('businessObject.categories.' + row.descriptor.category) }}</el-tag>
          </template>
          <template #operations="{ row }">
            <el-button link type="primary" :disabled="busy" v-operation="'BusinessObject.configuration'" @click="open(row.descriptor)">
              {{ t(resolveConfigurationStatus(row) === 'UNCONFIGURED' ? 'businessObject.listView.startConfigure' : 'businessObject.listView.manageConfigure') }}
            </el-button>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')" /></template>
          <template #pagination>
            <AppPagination v-model:current-page="page" v-model:page-size="size" :total="filtered.length" layout="total, sizes, prev, pager, next" @size-change="page = 1" />
          </template>
        </ManagementTable>
      </template>
    </BusinessWorkspace>

    <TabbedDetailTemplate v-else master-data system-last>
      <template #header>
        <PageHeader :title="name(selected)" always-show-title :back-disabled="busy || releasing" :back-label="t('businessObject.studio.back')" @back="closeDetail">
          <template #actions>
            <el-button :disabled="busy || releasing" @click="openContractReference()">
              <AppIcon name="information" :size="18" /><span>{{ t('businessObject.boundary.contractReference') }}</span>
            </el-button>
            <el-button v-if="draftAudit" link type="primary" @click="auditDetail = draftAudit">{{ t('recordAudit.view') }}</el-button>
            <el-button v-if="publishedHistory.length" :disabled="busy || releasing" @click="historyDialogOpen = true">
              {{ t('businessObject.boundary.historyTitle') }} ({{ publishedHistory.length }})
            </el-button>
            <el-button v-if="orchestrationModes.length && !canvasOpen && !previewOpen" :disabled="busy || releasing" @click="goStep(1)">
              {{ tr('openBoard') }}
            </el-button>
            <el-button v-if="canvasOpen || previewOpen" :disabled="busy || releasing" @click="goStep(0)">
              {{ t('businessObject.boundary.exitCanvas') }}
            </el-button>
            <template v-if="showBindingActions">
              <el-button v-operation="'BusinessObject.save'" :disabled="releasing || !bindings.length" :loading="busy" @click="save()">{{ guide('saveDraft') }}</el-button>
              <el-button v-operation="'BusinessObject.publish'" type="primary" :disabled="releasing || !bindings.length || !candidateReady" :loading="busy" @click="save(true)">{{ guide('publishBinding') }}</el-button>
            </template>
            <el-button
              v-if="activeTab === 'review' && !canvasOpen && !previewOpen && queue.length"
              v-operation="'BusinessObject.release'"
              type="primary"
              :loading="releasing"
              :disabled="busy || !readyRelease || releasing"
              @click="releaseAll"
            >
              {{ tr('releaseAll') }}
            </el-button>
          </template>
          <template #meta>
            <el-tag effect="plain" class="catalog-object-code">{{ selected.objectType }}</el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{ t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled') }}
            </el-tag>
            <el-tag type="info" :title="t('businessObject.contractVersion')">v{{ selected.version }}</el-tag>
            <el-tag v-if="hasUnsavedWork" type="warning">{{ tr('unpublished') }}</el-tag>
          </template>
        </PageHeader>
      </template>

      <template #content>
        <ContractReferenceDialog v-model="contractDialogOpen" :descriptor="selected" :relations="objectRelations" :catalog-rows="rows" :initial-tab="contractDialogTab" />
        <ManagedDialog :model-value="!!auditDetail" :title="t('recordAudit.title')" @update:model-value="visible => { if (!visible) auditDetail = undefined; }">
          <RecordAuditDetails v-if="auditDetail" :audit="auditDetail" dialog />
        </ManagedDialog>
        <PublishedHistoryDialog
          v-model="historyDialogOpen"
          :history="publishedHistory"
          :busy="busy"
          @view-audit="auditDetail = $event"
          @restore="restoreSnapshotToDraft"
        />

        <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
        <el-alert v-if="savedFeedback" :title="savedFeedback" type="success" :closable="false" />

        <el-card shadow="never" class="detail-section workbench-summary-card">
          <dl class="detail-field-grid m-0">
            <div class="detail-readonly-field">
              <dt>{{ t('businessObject.studio.revision') }}</dt>
              <dd>{{ revision < 0 ? statusText('none') : revision }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ statusText('bindingVersion') }}</dt>
              <dd>{{ published > 0 ? 'v' + published : statusText('unpublished') }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ guide('readinessTitle') }}</dt>
              <dd class="summary-inline">
                <el-tag class="app-status-tag" :type="failedChecks.length || checkState === 'failed' ? 'warning' : checkSummary.total ? 'success' : 'info'">{{ checkLabel }}</el-tag>
                <span v-if="checkSummary.excluded" class="muted-note">{{ t('businessObject.configSummary.excluded', { count: checkSummary.excluded }) }}</span>
              </dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t('businessObject.boundary.releaseQueue') }}</dt>
              <dd class="summary-inline">
                <el-tag class="app-status-tag" :type="queue.length ? 'warning' : 'info'">{{ queue.length }}</el-tag>
                <el-button v-if="queue.length || failedChecks.length" link type="primary" @click="canvasStep = 0; activeTab = 'review'">{{ tr('review') }}</el-button>
              </dd>
            </div>
          </dl>
        </el-card>
      </template>

      <template #tabs>
        <div class="workbench-tabs-host" :inert="releasing" v-loading="releasing">
          <div v-if="canvasOpen || previewOpen" class="canvas-workspace">
            <div class="object-studio" :class="{ 'with-canvas': canvasOpen, 'canvas-wide': canvasOpen && expanded }">
              <RelationCanvas v-if="journey" v-show="canvasOpen" ref="canvas" :targets="actionEditor?.targets ?? []" @connect="connectNode"
                :journey="journey" :active="activeNode" :expanded="expanded" @pick="pickNode" @expand="expanded = !expanded" />
              <ScenarioPreview v-if="journey" v-show="previewOpen" :journey="journey" :scene="scene" />
            </div>
            <div class="wizard-footer">
              <el-button @click="goStep(0)">{{ t('businessObject.boundary.exitCanvas') }}</el-button>
              <el-button v-if="previewOpen" @click="goStep(1)">{{ tr('back') }}</el-button>
              <el-button v-if="canvasOpen" type="primary" @click="goStep(2)">{{ tr('nextSimulation') }}</el-button>
              <el-button v-if="previewOpen" type="primary" @click="goStep(3)">{{ tr('nextCheck') }}</el-button>
            </div>
          </div>

          <el-tabs v-show="!canvasOpen && !previewOpen" v-model="activeTab" class="detail-primary-tabs">
            <el-tab-pane name="overview" :label="t('businessObject.boundary.tabOverview')">
              <WorkbenchOverviewTab
                v-model:capability-query="capabilityQuery"
                :platform-disabled="selectedCatalogRow?.enabled === false"
                :queue-labels="queue.map(job => job.label)"
                :failed-count="failedChecks.length"
                :failure-summary="failureSummary"
                :configuration-rows="configurationRows"
                :config-modes="configModes"
                :capability-rows="capabilityRows"
                :visible-capabilities="visibleCapabilities"
                :published-version="published"
                :coding-loaded="codingState === 'loaded'"
                :has-published-bindings="!!publishedBindings"
                :can-configure-capability="canConfigureCapability"
                @open-mode="openMode"
                @configure-capability="configureCapability"
              />
            </el-tab-pane>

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
                    <el-radio-button v-for="key in configModes" :key="key" :value="key">{{ guide(key) }}</el-radio-button>
                  </el-radio-group>
                  <InfoHint v-if="currentMode" :content="taskHint(currentMode)" />
                </div>
                <el-empty v-if="!configModes.length" :description="guide('noActions')" :image-size="48" />

                <section v-if="hasCoding" v-show="currentMode === 'coding'" ref="codingSection" tabindex="-1" :aria-label="t('coding.bindingsTitle')">
                  <KeepAlive>
                    <CodingConfiguration v-if="activeTab === 'configure' && currentMode === 'coding'" :key="selected.objectType" :descriptor="selected"
                      :focus-field="codingFocus" :api="api" :error-text="errorText" @loaded="acceptEncoders" @clear-focus="codingFocus = ''" />
                  </KeepAlive>
                </section>

                <WorkbenchBindingsEditor
                  v-if="pageOperations(selected).length"
                  v-show="isBinding"
                  ref="bindingsEditor"
                  v-model:show-diff-panel="showDiffPanel"
                  :descriptor="selected"
                  :bindings="bindings"
                  :published-version="published"
                  :busy="busy"
                  :only-workflow="onlyWorkflow"
                  :focused-capability="focusedCapability"
                  :changed-diff-rows="changedDiffRows"
                  :workflows="workflows"
                  :print-scenes="printScenes"
                  @clear-focus="focusedCapability = undefined"
                  @reload="open(selected)"
                  @add-binding="addBinding"
                  @refresh-workflows="refreshWorkflowOptions"
                  @create-workflow="createWorkflow"
                />
              </div>
            </el-tab-pane>

            <el-tab-pane name="review" :label="queue.length ? `${tr('review')} (${queue.length})` : tr('review')">
              <WorkbenchReviewTab
                :allowed="allowed"
                :queue="queue"
                :review-items="reviewItems"
                :receipt="receipt"
                :changed-diff-rows="changedDiffRows"
                :checks="checks"
                :readiness-rows="readinessRows"
                :dependency-checks="dependencyChecks"
                :failed-count="failedChecks.length"
                :check-total="checkSummary.total"
                :check-excluded="checkSummary.excluded"
                :check-label="checkLabel"
                :busy="busy"
                @open-mode="openMode"
                @inspect-readiness="inspectReadiness"
                @configure-operation="configureOperationBinding"
              />
            </el-tab-pane>

            <el-tab-pane name="tracking" :label="tr('tracking')">
              <WorkbenchTrackingTab
                :published-bindings="publishedBindings ?? []"
                :published-history-count="publishedHistory.length"
                :impact-rows="actionEditor?.impact ?? []"
                @open-history="historyDialogOpen = true"
                @inspect-impact="inspectImpact"
              />
            </el-tab-pane>
          </el-tabs>

          <!-- 常驻专业编排子编辑器（保持草稿与状态，不随页签卸载） -->
          <OperationPlanEditor ref="actionEditor" :key="'operations-' + selected.objectType" :object="selected" :tab="editorTab('parallel')" :api="api" :error-text="errorText" @available="showPlans" @dirty="operationsDirty = $event" />
          <CreationPlanEditor :summary-visible="activeTab === 'overview' && !canvasOpen && !previewOpen && orchestrationModes.includes('creation')" ref="syncEditor" :key="'creation-' + selected.objectType" :object="selected" :tab="editorTab('creation')" :api="api" :error-text="errorText" @dirty="creationDirty = $event" />
          <StudioRuntime ref="runtimeEditor" :key="selected.objectType" :type="selected.objectType" :tab="editorTab('arrival')" :api="api" :error-text="errorText" @available="runtimeTarget = $event" />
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
.catalog-object-code{max-width:100%;height:auto;min-height:var(--el-component-size-small);white-space:normal;overflow-wrap:anywhere}
.muted-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.object-studio{display:grid;gap:var(--app-section-gap)}
.object-studio.canvas-wide{grid-template-columns:minmax(0,1fr)}
.object-studio.with-canvas:not(.canvas-wide){grid-template-columns:minmax(0,1.25fr) minmax(360px,1fr);align-items:start}
.wizard-footer{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:8px;padding-top:var(--app-content-padding)}
.wizard-footer .el-button{margin:0}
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
@media(max-width:760px){.object-filter-select{width:100%}}
</style>
