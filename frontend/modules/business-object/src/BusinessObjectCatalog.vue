<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader,
  VxeTable, VxeColumn, AppPagination, FloatingError, InfoHint, setErrorFeedback,
  type ManagementColumn
} from '@appnexus/ui';
import { AppIcon, type PlatformIconName } from '@appnexus/icons';
import { capabilityDirectory } from './capabilityDirectory';
import { declaredOutcomes } from './declaredOutcomes';
import { governanceBucket, isTenantConfigurable, resolveGovernanceTier } from './bindingDiff';
import ContractModelPanel from './contract/ContractModelPanel.vue';
import ContractAccessPanel from './contract/ContractAccessPanel.vue';
import ContractOperationsPanel from './contract/ContractOperationsPanel.vue';
import ContractRelationsPanel from './contract/ContractRelationsPanel.vue';
import ContractLifecyclePanel from './contract/ContractLifecyclePanel.vue';
import type { BusinessObjectApi, CatalogRow, Descriptor, PageRelationshipEditor } from './index';

/** 平台业务对象目录与治理工作台；仅管理契约全貌、平台启停、可配置对象租户开放及入口管控，不读取租户草稿或业务原文。 */
const props = defineProps<{ api: BusinessObjectApi; errorText: (e: unknown) => string }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const name = (d: Descriptor) => (locale.value.startsWith('zh') ? d.nameZh : d.nameEn);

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

const emptyFilters = {
  bucket: 'business' as 'business' | 'system' | 'all',
  keyword: '',
  category: undefined as Descriptor['category'] | undefined,
  state: undefined as 'enabled' | 'disabled' | undefined
};
const searchFilters = ref({ ...emptyFilters });
const appliedFilters = ref({ ...emptyFilters });
const states = ['enabled', 'disabled'] as const;

const categories = computed(() => [...new Set(rows.value.map(row => row.descriptor.category))].sort());
const bucketCounts = computed(() => ({
  business: rows.value.filter(row => governanceBucket(row) === 'business').length,
  system: rows.value.filter(row => governanceBucket(row) === 'system').length,
  all: rows.value.length
}));

const filtered = computed(() => {
  const { bucket, keyword, category, state } = appliedFilters.value;
  const q = keyword.trim().toLowerCase();
  return rows.value.filter(row => {
    const { descriptor, enabled } = row;
    if (bucket !== 'all' && governanceBucket(row) !== bucket) return false;
    if (category && descriptor.category !== category) return false;
    if (state && state !== (enabled ? 'enabled' : 'disabled')) return false;
    if (!q) return true;
    return [descriptor.objectType, descriptor.module, name(descriptor)]
      .some(value => value.toLowerCase().includes(q));
  });
});

function switchBucket(bucket: 'business' | 'system' | 'all') {
  searchFilters.value.bucket = bucket;
  appliedFilters.value.bucket = bucket;
  page.value = 1;
}
function applyFilters() {
  appliedFilters.value = { ...searchFilters.value };
  page.value = 1;
}
function resetFilters() {
  searchFilters.value = { ...emptyFilters, bucket: searchFilters.value.bucket };
  applyFilters();
}
const paged = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value));

const columns = computed<ManagementColumn[]>(() => [
  { key: 'state', label: t('businessObject.state'), width: 110 },
  { key: 'tier', label: t('businessObject.boundary.tier'), minWidth: 145 },
  { key: 'objectType', label: t('businessObject.code'), minWidth: 180 },
  { key: 'name', label: t('businessObject.name'), minWidth: 160 },
  { key: 'category', label: t('businessObject.category'), minWidth: 130 },
  { key: 'module', label: t('businessObject.module'), minWidth: 115 },
  { key: 'version', label: t('businessObject.contractVersion'), width: 110 },
  { key: 'operations', label: t('businessObject.operations'), minWidth: 200, fixed: 'right' }
]);

const selected = ref<Descriptor>();
const dialog = ref(false);
const detailTab = ref('declaration');
const objectInfoOpen = ref(false);
const tenants = ref<Awaited<ReturnType<BusinessObjectApi['tenants']>>>([]);
const grants = ref<Awaited<ReturnType<BusinessObjectApi['grants']>>>([]);
const tenant = ref('');
const grantDialog = ref(false);
const pageEditor = ref<PageRelationshipEditor>({ revision: -1, relationships: [], candidates: [] });
const entryQuery = ref('');
const entryPage = ref(1);
const entryDetail = ref<EntryRow>();
const capabilityQuery = ref('');

// 平台研发临时提案（纯本地预览，不提交配置）
const extension = ref('');
const targetType = ref('');
const targetOperation = ref('');
const sourceField = ref('');
const targetField = ref('');
const outcome = ref('');

const selectedCatalogRow = computed(() =>
  rows.value.find(row => row.descriptor.objectType === selected.value?.objectType)
);
const selectedTier = computed(() =>
  selectedCatalogRow.value ? resolveGovernanceTier(selectedCatalogRow.value) : 'BASIC_BUSINESS_OBJECT'
);
const canGrantTenant = computed(() => isTenantConfigurable(selectedCatalogRow.value));
const objectRelations = computed(() => selectedCatalogRow.value?.relations ?? []);
const activeGrants = computed(() => grants.value.filter(row => row.enabled));
const grantCandidates = computed(() => {
  const active = new Set(activeGrants.value.map(row => row.tenant_id));
  return tenants.value.filter(row => !active.has(row.id));
});

const catalogGroups = [
  ['declaration', 'governance', 'pages'],
  ['model', 'capabilities', 'operations', 'relations', 'lifecycle'],
  ['dataAccess', 'checks']
];
const tasks = ['grants', 'entries', 'access', 'definition'] as const;
const icons: Record<string, PlatformIconName> = {
  grants: 'user', entries: 'monitor', access: 'shield', definition: 'branch',
  declaration: 'layers', governance: 'organization', pages: 'monitor', model: 'layers',
  capabilities: 'link', operations: 'branch', relations: 'organization',
  lifecycle: 'history', dataAccess: 'shield', checks: 'search'
};

function catalogLabel(key: string) {
  const labels: Record<string, string> = {
    declaration: 'overview', governance: 'grantsTitle', pages: 'entriesTitle',
    dataAccess: 'accessTitle', operations: 'definitionTitle'
  };
  return labels[key] ? guide(labels[key]) : t('businessObject.studio.' + key);
}

type EntryRow = PageRelationshipEditor['candidates'][number] & { controllable: boolean };
const entryEnabled = (operationId: string) =>
  pageEditor.value.relationships.some(item => item.operationId === operationId);

const entryRows = computed<EntryRow[]>(() => {
  const map = new Map<string, EntryRow>();
  for (const item of pageEditor.value.candidates) map.set(item.operationId, { ...item, controllable: true });
  for (const op of selected.value?.operations ?? []) {
    const push = (operationId: string, pageOperation?: Descriptor['operations'][number]['pageOperation']) => {
      if (!pageOperation || map.has(operationId)) return;
      map.set(operationId, { operationId, compatibleOperationCode: op.operationCode, permissionCode: op.permissionCode, pageOperation, controllable: false });
    };
    push(op.operationId, op.pageOperation);
    op.aliases?.forEach(alias => push(alias.operationId, alias.pageOperation));
  }
  const q = entryQuery.value.trim().toLowerCase();
  return [...map.values()].filter(row => !q || [
    row.operationId, row.compatibleOperationCode, row.permissionCode,
    row.pageOperation.nameZh, row.pageOperation.nameEn, row.pageOperation.pagePath,
    row.pageOperation.method, row.pageOperation.apiPath
  ].some(value => value?.toLowerCase().includes(q)));
});

const directory = computed(() => capabilityDirectory(rows.value.map(r => r.descriptor)));
const capabilityOperations = computed(() => new Map(
  selected.value?.operations.map(op => [op.operationCode, {
    id: op.operationId, label: locale.value.startsWith('zh') ? op.nameZh : op.nameEn
  }])
));
const codingFieldLabels = computed(() => new Map(
  selected.value?.fields.map(field => [field.key, locale.value.startsWith('zh') ? field.nameZh : field.nameEn])
));
const capabilityRows = computed(() => directory.value
  .filter(item => item.owner === selected.value?.objectType)
  .map(item => ({
    ...item,
    operationName: capabilityOperations.value.get(item.code)?.label,
    serviceName: t('businessObject.guide.capabilityServices.' + item.service),
    consumers: [...new Set(directory.value.filter(other => other.key === item.key)
      .map(other => other.operation + ' @' + other.ownerVersion))]
  }))
);
const visibleCapabilities = computed(() => {
  const q = capabilityQuery.value.trim().toLowerCase();
  if (!q) return capabilityRows.value;
  return capabilityRows.value.filter(row => [
    row.operation, row.operationName, row.service, row.serviceName, row.contract, ...row.consumers
  ].some(value => value?.toLowerCase().includes(q)));
});

const overviewCounts = computed(() => {
  const object = selected.value;
  if (!object) return [];
  return [
    { key: 'model', count: object.fields.length },
    { key: 'operations', count: object.operations.length },
    { key: 'governance', count: activeGrants.value.length },
    { key: 'pages', count: pageEditor.value.candidates.filter(entry => entryEnabled(entry.operationId)).length }
  ].map(item => ({ ...item, label: guide('count_' + item.key) }));
});

const transitions = computed(() => (selected.value ? declaredOutcomes(selected.value) : []));
const target = computed(() => rows.value.find(r => r.descriptor.objectType === targetType.value)?.descriptor);
const proposal = computed(() => ({
  objectType: selected.value?.objectType,
  version: selected.value?.version,
  extension: extension.value.trim() || undefined,
  source: transitions.value.find(row => JSON.stringify(row) === outcome.value),
  target: targetType.value || undefined,
  operation: targetOperation.value || undefined,
  mapping: sourceField.value || targetField.value ? [sourceField.value, targetField.value] : undefined
}));
const hasProposal = computed(() => !!(extension.value.trim() || targetType.value || sourceField.value || outcome.value));
const issues = computed(() => {
  const result: string[] = [];
  if (extension.value.trim()) result.push(selected.value?.fields.some(f => f.key === extension.value.trim()) ? 'duplicate' : 'review');
  if (targetType.value || sourceField.value || outcome.value) {
    if (!outcome.value || !targetOperation.value || !targetField.value || !sourceField.value) result.push('incomplete');
    else if (selected.value?.fields.find(f => f.key === sourceField.value)?.type !== target.value?.fields.find(f => f.key === targetField.value)?.type) result.push('mismatch');
    result.push('unverified');
  }
  return result;
});
const proposalText = computed(() => JSON.stringify(proposal.value, null, 2));

function clearTarget() {
  targetOperation.value = '';
  targetField.value = '';
  if (!targetType.value) { sourceField.value = ''; outcome.value = ''; }
}
function resetProposal() {
  clearTarget(); extension.value = ''; targetType.value = ''; sourceField.value = ''; outcome.value = '';
}
async function copyProposal() {
  try { await navigator.clipboard.writeText(proposalText.value); ElMessage.success(guide('proposalCopied')); }
  catch { ElMessage.error(guide('proposalCopyFailed')); }
}

async function run(action: () => Promise<void>) {
  busy.value = true; error.value = '';
  try { await action(); }
  catch (e) { await setErrorFeedback(error, props.errorText(e)); }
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
async function followReference(type: string, contract: string) {
  const item = rows.value.find(r => r.descriptor.objectType === type);
  if (!item) return;
  await open(item.descriptor);
  if (dialog.value && selected.value?.objectType === type) {
    detailTab.value = 'capabilities';
    capabilityQuery.value = contract;
  }
}
async function open(d: Descriptor) {
  if (dialog.value && hasProposal.value) {
    try { await ElMessageBox.confirm(t('businessObject.studio.discard'), t('businessObject.reload'), { type: 'warning' }); }
    catch { return; }
  }
  detailTab.value = 'declaration';
  capabilityQuery.value = '';
  entryDetail.value = undefined;
  entryQuery.value = '';
  entryPage.value = 1;
  resetProposal();
  selected.value = d;
  await run(async () => {
    [tenants.value, grants.value, pageEditor.value] = await Promise.all([
      props.api.tenants(), props.api.grants(d.objectType), props.api.pageRelationships(d.objectType)
    ]);
    tenant.value = '';
    dialog.value = true;
  });
}
async function closeDetail() {
  if (busy.value) return;
  if (hasProposal.value) {
    try { await ElMessageBox.confirm(t('businessObject.studio.discard'), t('businessObject.studio.back'), { type: 'warning' }); }
    catch { return; }
  }
  dialog.value = false;
}
async function activate(row: CatalogRow) {
  await run(async () => {
    await props.api.activate(row.descriptor.objectType, row.revision, !row.enabled);
    ElMessage.success(t('businessObject.saved'));
    await load();
  });
}
async function grant(tenantId: string, enabled: boolean) {
  if (!selected.value || !tenantId) return;
  if (!enabled) {
    try { await ElMessageBox.confirm(t('businessObject.revokeConfirm'), t('businessObject.revoke'), { type: 'warning' }); }
    catch { return; }
  }
  await run(async () => {
    await props.api.grant(selected.value!.objectType, tenantId, enabled);
    grants.value = await props.api.grants(selected.value!.objectType);
    if (enabled) { tenant.value = ''; grantDialog.value = false; }
    ElMessage.success(t('businessObject.saved'));
  });
}
async function controlEntry(operationId: string) {
  if (!selected.value) return;
  const enabled = !entryEnabled(operationId);
  let reason = '';
  try {
    reason = (await ElMessageBox.prompt(
      t('businessObject.controlReason'),
      t(enabled ? 'businessObject.enableEntry' : 'businessObject.disableEntry'),
      { inputValidator: value => !!value?.trim() && value.length <= 200, inputErrorMessage: t('businessObject.controlReason'), type: 'warning' }
    )).value;
  } catch { return; }
  await run(async () => {
    pageEditor.value = await props.api.controlPage(selected.value!.objectType, pageEditor.value.revision, operationId, enabled, reason);
    ElMessage.success(t('businessObject.saved'));
  });
}
function navigate(key: string) {
  const pages: Record<string, string> = { grants: 'governance', entries: 'pages', access: 'dataAccess', definition: 'operations' };
  detailTab.value = pages[key] ?? key;
}
function tierTagType(row: CatalogRow) {
  const tier = resolveGovernanceTier(row);
  return tier === 'CONFIGURABLE_BUSINESS_OBJECT' ? 'success' : tier === 'SYSTEM_RESOURCE' ? 'warning' : 'info';
}

onMounted(load);
</script>
<template>
  <div class="management-page">
    <BusinessWorkspace v-if="!dialog || !selected" :title="t('businessObject.platformTitle')">
      <template #feedback>
        <FloatingError v-if="error && !dialog" :title="error" scope="error" type="error" :closable="false">
          <el-button v-operation="'BusinessObject.catalog'" text @click="load">{{t('businessObject.refresh')}}</el-button>
        </FloatingError>
      </template>
      <template #search>
        <div class="management-filter">
          <el-form v-if="registryOpen" inline @submit.prevent>
            <el-form-item :label="t('businessObject.search')">
              <el-input v-model="registrySearch" clearable :placeholder="t('businessObject.directorySearch')"/>
            </el-form-item>
            <el-button @click="registryOpen=false;registryRows=[];registrySearch=''">{{t('businessObject.studio.back')}}</el-button>
          </el-form>
          <el-form v-else inline @submit.prevent="applyFilters">
            <el-form-item :label="t('businessObject.boundary.scopeView')">
              <el-radio-group :model-value="searchFilters.bucket" @change="switchBucket($event as 'business'|'system'|'all')">
                <el-radio-button value="business">{{t('businessObject.boundary.bucketBusiness')}} ({{bucketCounts.business}})</el-radio-button>
                <el-radio-button value="system">{{t('businessObject.boundary.bucketSystem')}} ({{bucketCounts.system}})</el-radio-button>
                <el-radio-button value="all">{{t('businessObject.boundary.bucketAll')}} ({{bucketCounts.all}})</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item :label="t('businessObject.search')">
              <el-input v-model="searchFilters.keyword" clearable />
            </el-form-item>
            <el-form-item :label="t('businessObject.category')">
              <el-select v-model="searchFilters.category" class="object-filter-select" clearable :placeholder="t('businessObject.allCategories')">
                <el-option v-for="category in categories" :key="category" :label="t('businessObject.categories.' + category)" :value="category" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.state')">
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
          <template #titleHelp><InfoHint :content="t('businessObject.registry.hint')"/></template>
          <template #name="{row}">{{locale.startsWith('zh')?row.nameZh:row.nameEn}}</template>
          <template #state="{row}"><el-tag :type="row.state==='INSTALLED'?'info':'warning'">{{t('businessObject.registry.'+row.state)}}</el-tag></template>
          <template #references="{row}">
            <el-select v-if="row.references.length" filterable :placeholder="t('businessObject.directoryConsumers')"
              :model-value="undefined" @change="index=>followReference(row.references[index].type,row.references[index].contract)">
              <el-option v-for="(ref,index) in row.references" :key="index" :value="index"
                :label="ref.operation+' @'+ref.version+' · '+ref.contract+' @'+ref.contractVersion"/>
            </el-select>
            <span v-else>{{t('businessObject.registry.unbound')}}</span>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')"/></template>
        </ManagementTable>
        <ManagementTable v-else :title="t('businessObject.platformTitle')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
          <template #actions>
            <el-button v-operation="'BusinessObject.capabilities'" :loading="busy" @click="loadRegistry">{{t('businessObject.registry.title')}}</el-button>
          </template>
          <template #titleHelp><InfoHint :content="t('businessObject.catalogBoundary')" /></template>
          <template #state="{row}"><el-tag class="app-status-tag" :type="row.enabled?'success':'info'">{{t(row.enabled?'businessObject.enabled':'businessObject.disabled')}}</el-tag></template>
          <template #tier="{row}"><el-tag class="app-status-tag" :type="tierTagType(row)">{{t('businessObject.boundary.tiers.'+resolveGovernanceTier(row))}}</el-tag></template>
          <template #objectType="{row}">{{row.descriptor.objectType}}</template>
          <template #name="{row}">{{name(row.descriptor)}}</template>
          <template #category="{row}"><el-tag type="info">{{t('businessObject.categories.'+row.descriptor.category)}}</el-tag></template>
          <template #module="{row}">{{row.descriptor.module}}</template>
          <template #version="{row}">v{{row.descriptor.version}}</template>
          <template #operations="{row}">
            <el-button link type="primary" :disabled="busy" v-operation="'BusinessObject.relationships'" @click="open(row.descriptor)">{{t('businessObject.viewDetails')}}</el-button>
            <el-button v-operation="'BusinessObject.state'" link :type="row.enabled?'danger':'primary'" :disabled="busy" @click="activate(row)">{{t(row.enabled?'businessObject.disable':'businessObject.enable')}}</el-button>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')" /></template>
          <template #pagination><AppPagination v-model:current-page="page" v-model:page-size="size" :total="filtered.length" layout="total, sizes, prev, pager, next" @size-change="page=1" /></template>
        </ManagementTable>
      </template>
    </BusinessWorkspace>

    <TabbedDetailTemplate v-else master-data system-last class="catalog-detail">
      <template #header>
        <PageHeader :title="name(selected)" always-show-title :back-disabled="busy" :back-label="t('businessObject.studio.back')" @back="closeDetail">
          <template #actions>
            <el-button @click="objectInfoOpen=true">
              <AppIcon name="information" :size="18"/><span>{{guide('objectInfo')}}</span>
            </el-button>
          </template>
          <template #meta>
            <el-tag effect="plain" class="catalog-object-code">{{selected.objectType}}</el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
            </el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="tierTagType(selectedCatalogRow)">
              {{t('businessObject.boundary.tiers.'+selectedTier)}}
            </el-tag>
            <el-tag type="info" :title="t('businessObject.contractVersion')">v{{selected.version}}</el-tag>
          </template>
        </PageHeader>
      </template>
      <template #content>
        <ManagedDialog v-model="objectInfoOpen" :title="guide('objectInfo')" width="min(520px, calc(100vw - 32px))">
          <el-descriptions :column="1" class="catalog-readonly">
            <el-descriptions-item :label="t('businessObject.name')">{{name(selected)}}</el-descriptions-item>
            <el-descriptions-item :label="t('businessObject.code')">{{selected.objectType}}</el-descriptions-item>
            <el-descriptions-item :label="t('businessObject.boundary.tier')">{{t('businessObject.boundary.tiers.'+selectedTier)}}</el-descriptions-item>
            <el-descriptions-item v-if="selectedCatalogRow" :label="t('businessObject.state')">
              <el-tag class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
                {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item :label="t('businessObject.module')">{{selected.module}}</el-descriptions-item>
            <el-descriptions-item :label="t('businessObject.category')">{{t('businessObject.categories.'+selected.category)}}</el-descriptions-item>
            <el-descriptions-item :label="t('businessObject.contractVersion')">{{selected.version}}</el-descriptions-item>
          </el-descriptions>
        </ManagedDialog>
        <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />

        <div class="journey-shell">
          <div class="object-studio">
            <nav class="studio-menu" :aria-label="t('businessObject.studio.title')">
              <template v-for="(items,i) in catalogGroups" :key="i">
                <strong>{{guide('section'+i)}}</strong>
                <el-button v-for="item in items" :key="item" text :bg="detailTab===item" :type="detailTab===item?'primary':'default'"
                  :aria-current="detailTab===item?'page':undefined" @click="detailTab=item">
                  <AppIcon :name="icons[item]" :size="16"/>{{catalogLabel(item)}}
                </el-button>
              </template>
            </nav>

            <div class="object-contract-sections" :aria-label="catalogLabel(detailTab)">
              <template v-if="detailTab==='declaration'">
                <div class="task-list scene-grid catalog-grid">
                  <div v-for="key in tasks" :key="key" class="task-row">
                    <span class="catalog-symbol"><AppIcon :name="icons[key]" :size="20"/></span>
                    <div><b>{{guide(key+'Title')}}</b><p>{{guide(key+'Summary')}}</p></div>
                    <el-button :link="key!==tasks[0]" type="primary" @click="navigate(key)">{{guide(key+'Action')}}<AppIcon name="arrowRight" :size="17"/></el-button>
                  </div>
                </div>
                <el-card shadow="never" class="detail-section catalog-stats">
                  <template #header><h2 class="detail-section-title">{{guide('statistics')}}</h2></template>
                  <div class="catalog-counts">
                    <el-button v-for="item in overviewCounts" :key="item.key" text bg @click="detailTab=item.key">
                      <span><b>{{item.count}}</b>{{item.label}}</span><AppIcon name="arrowRight" :size="16"/>
                    </el-button>
                  </div>
                </el-card>
              </template>

              <ContractModelPanel v-if="detailTab==='model'" :descriptor="selected" />
              <ContractRelationsPanel v-if="detailTab==='relations'" :descriptor="selected" :relations="objectRelations" :catalog-rows="rows" />
              <ContractOperationsPanel v-if="detailTab==='operations'" :descriptor="selected" />
              <ContractLifecyclePanel v-if="detailTab==='lifecycle'" :descriptor="selected" />
              <ContractAccessPanel v-if="detailTab==='dataAccess'" :descriptor="selected" platform />

              <template v-if="detailTab==='capabilities'">
                <el-card shadow="never" class="detail-section catalog-panel capability-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">
                        {{t('businessObject.capabilityOverview')}}
                        <el-tag type="info">{{visibleCapabilities.length}}</el-tag>
                        <InfoHint :content="t('businessObject.capabilityOverviewHint')"/>
                      </h2>
                      <el-input v-if="capabilityRows.length" v-model="capabilityQuery" class="entry-search" clearable
                        :placeholder="guide('capabilitySearch')" :aria-label="guide('capabilitySearch')">
                        <template #prefix><AppIcon name="search" :size="18"/></template>
                      </el-input>
                    </div>
                  </template>
                  <el-empty v-if="!capabilityRows.length" :description="t('businessObject.noConfigurableCapabilities')" :image-size="48"/>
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
                    <VxeColumn :title="t('businessObject.directoryConsumers')" min-width="182">
                      <template #default="{row}">
                        <div v-for="consumer in row.consumers" :key="consumer" class="entry-code">{{consumer}}</div>
                      </template>
                    </VxeColumn>
                    <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48"/></template>
                  </VxeTable>
                </el-card>
                <el-card shadow="never" class="detail-section catalog-panel capability-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">
                        {{t('businessObject.codingDeclaration')}}
                        <el-tag type="info">{{selected.codingFields?.length ?? 0}}</el-tag>
                        <InfoHint :content="t('businessObject.codingDeclarationHint')"/>
                      </h2>
                    </div>
                  </template>
                  <VxeTable v-if="selected.codingFields?.length" :data="selected.codingFields" :min-height="0" :column-config="{resizable:true}" border="inner">
                    <VxeColumn :title="t('coding.field')" min-width="165">
                      <template #default="{row}">
                        <strong v-if="codingFieldLabels.get(row.field)">{{codingFieldLabels.get(row.field)}}</strong>
                        <div class="entry-code">{{row.field}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.action')" min-width="220">
                      <template #default="{row}">
                        <strong v-if="capabilityOperations.get(row.operationCode)?.label">{{capabilityOperations.get(row.operationCode)?.label}}</strong>
                        <div class="entry-code">{{capabilityOperations.get(row.operationCode)?.id || selected.objectType+'.'+row.operationCode}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn field="maxLength" :title="t('businessObject.codingMaxLength')" min-width="145" align="right"/>
                  </VxeTable>
                  <el-empty v-else :description="t('businessObject.noCodingDeclaration')" :image-size="48"/>
                </el-card>
              </template>

              <template v-if="detailTab==='pages'">
                <el-card shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{t('businessObject.pageRelations')}} <el-tag type="info">{{entryRows.length}}</el-tag></h2>
                      <el-input v-model="entryQuery" class="entry-search" clearable :aria-label="guide('entrySearch')" :placeholder="guide('entrySearch')" @input="entryPage=1">
                        <template #prefix><AppIcon name="search" :size="18"/></template>
                      </el-input>
                    </div>
                  </template>
                  <VxeTable :data="entryRows.slice((entryPage-1)*10,entryPage*10)" :min-height="0" :column-config="{resizable:true}" border="inner">
                    <VxeColumn :title="t('businessObject.pageOperation')" min-width="190">
                      <template #default="{row}">
                        <strong>{{locale.startsWith('zh') ? row.pageOperation.nameZh : row.pageOperation.nameEn}}</strong>
                        <div class="entry-code">{{row.operationId}}</div>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="guide('entryEndpoint')" min-width="285" width="40%">
                      <template #default="{row}">
                        <div class="entry-path">{{row.pageOperation.pagePath || '—'}}</div>
                        <div class="entry-api">
                          <el-tag size="small">{{row.pageOperation.method}}</el-tag>
                          <code>{{row.pageOperation.apiPath}}</code>
                        </div>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.state')" min-width="100">
                      <template #default="{row}">
                        <el-tag class="app-status-tag" :type="entryEnabled(row.operationId) ? 'success' : row.controllable ? 'warning' : 'info'">
                          {{entryEnabled(row.operationId) ? t('businessObject.enabled') : row.controllable ? t('businessObject.disabled') : guide('declaredOnly')}}
                        </el-tag>
                      </template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.operations')" min-width="170">
                      <template #default="{row}">
                        <el-button link type="primary" @click="entryDetail=row">{{guide('entryDetails')}}</el-button>
                        <el-button v-if="row.controllable" v-operation="'BusinessObject.control'" link :type="entryEnabled(row.operationId)?'danger':'primary'" :disabled="busy" @click="controlEntry(row.operationId)">
                          {{t(entryEnabled(row.operationId)?'businessObject.disableEntry':'businessObject.enableEntry')}}
                        </el-button>
                      </template>
                    </VxeColumn>
                  </VxeTable>
                  <AppPagination v-if="entryRows.length>10" v-model:current-page="entryPage" :page-size="10" :total="entryRows.length" layout="prev, pager, next"/>
                </el-card>
                <ManagedDialog :model-value="!!entryDetail" :title="guide('entryTitle')" @update:model-value="visible => { if (!visible) entryDetail=undefined }">
                  <template #headerActions><InfoHint :content="t('businessObject.pageRelationHint')" /></template>
                  <template v-if="entryDetail">
                    <el-descriptions :column="1" class="catalog-readonly entry-detail">
                      <el-descriptions-item :label="t('businessObject.pageOperation')">{{locale.startsWith('zh') ? entryDetail.pageOperation.nameZh : entryDetail.pageOperation.nameEn}}</el-descriptions-item>
                      <el-descriptions-item :label="t('businessObject.studio.operationId')">{{entryDetail.operationId}}</el-descriptions-item>
                      <el-descriptions-item :label="t('businessObject.action')">{{entryDetail.compatibleOperationCode}}</el-descriptions-item>
                      <el-descriptions-item :label="t('businessObject.studio.pagePath')">{{entryDetail.pageOperation.pagePath || '—'}}</el-descriptions-item>
                      <el-descriptions-item :label="t('businessObject.businessEndpoint')">{{entryDetail.pageOperation.method}} {{entryDetail.pageOperation.apiPath}}</el-descriptions-item>
                      <el-descriptions-item :label="t('businessObject.permission')">{{entryDetail.permissionCode || '—'}}</el-descriptions-item>
                    </el-descriptions>
                  </template>
                </ManagedDialog>
              </template>

              <template v-if="detailTab==='governance'">
                <el-card shadow="never" class="detail-section catalog-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{guide('count_governance')}} <InfoHint :content="guide('grantHint')" /> <el-tag type="info">{{activeGrants.length}}</el-tag></h2>
                      <el-button v-if="canGrantTenant" v-operation="'BusinessObject.grant'" type="primary" :disabled="busy" @click="tenant='';grantDialog=true">
                        <AppIcon name="add" :size="18"/>{{guide('grantTenant')}}
                      </el-button>
                    </div>
                  </template>
                  <el-alert v-if="!canGrantTenant" type="info" :closable="false" :title="t('businessObject.boundary.grantBlocked.'+selectedTier)"/>
                  <VxeTable :data="activeGrants" :min-height="0" border="inner" :column-config="{resizable:true}">
                    <VxeColumn :title="t('businessObject.tenant')" min-width="160" width="54%">
                      <template #default="{row}">{{tenants.find(v=>v.id===row.tenant_id)?.name || row.tenant_id}}</template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.state')" min-width="90">
                      <template #default><el-tag class="app-status-tag" type="success">{{t('businessObject.enabled')}}</el-tag></template>
                    </VxeColumn>
                    <VxeColumn :title="t('businessObject.operations')" min-width="120">
                      <template #default="{row}">
                        <el-button v-operation="'BusinessObject.grant'" link type="danger" :disabled="busy" @click="grant(row.tenant_id,false)">{{t('businessObject.revoke')}}</el-button>
                      </template>
                    </VxeColumn>
                  </VxeTable>
                </el-card>
                <ManagedDialog v-if="canGrantTenant" v-model="grantDialog" :title="guide('grantTenant')" width="min(480px, calc(100vw - 32px))" :busy="busy" :close-on-click-modal="false" :close-on-press-escape="!busy">
                  <el-form v-if="grantCandidates.length" label-position="top" class="business-border-label-form catalog-grant-dialog" @submit.prevent>
                    <el-form-item :label="t('businessObject.tenant')" required>
                      <el-select v-model="tenant" filterable :disabled="busy">
                        <el-option v-for="item in grantCandidates" :key="item.id" :label="item.name" :value="item.id"/>
                      </el-select>
                    </el-form-item>
                  </el-form>
                  <el-empty v-else :description="guide('noGrantCandidates')" :image-size="64"/>
                  <template #footer>
                    <el-button :disabled="busy" @click="grantDialog=false">{{guide('cancelGrant')}}</el-button>
                    <el-button v-if="grantCandidates.length" v-operation="'BusinessObject.grant'" type="primary" :disabled="!tenant" :loading="busy" @click="grant(tenant,true)">{{t('businessObject.authorize')}}</el-button>
                  </template>
                </ManagedDialog>
              </template>

              <template v-if="detailTab==='checks'">
                <el-card shadow="never" class="detail-section catalog-panel check-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{guide('proposalTitle')}} <InfoHint :content="t('businessObject.studio.proposal')" /> <el-tag type="info">{{guide('reviewOnly')}}</el-tag></h2>
                    </div>
                  </template>
                  <el-form label-position="top" class="business-border-label-form detail-field-grid" @submit.prevent>
                    <el-form-item :label="t('businessObject.studio.extension')">
                      <el-input v-model="extension" maxlength="64" show-word-limit clearable :placeholder="guide('extensionPlaceholder')"/>
                    </el-form-item>
                    <el-form-item v-if="transitions.length" :label="t('businessObject.studio.target')">
                      <el-select v-model="targetType" clearable filterable @change="clearTarget">
                        <el-option v-for="row in rows.filter(r=>r.descriptor.objectType!==selected?.objectType)" :key="row.descriptor.objectType" :label="name(row.descriptor)" :value="row.descriptor.objectType"/>
                      </el-select>
                    </el-form-item>
                    <template v-if="transitions.length && target">
                      <el-form-item :label="t('businessObject.outcomes')">
                        <el-select v-model="outcome" clearable>
                          <el-option v-for="row in transitions" :key="JSON.stringify(row)" :value="JSON.stringify(row)" :label="[row.operation,row.reference,row.result].join(' · ')" />
                        </el-select>
                      </el-form-item>
                      <el-form-item :label="guide('targetAction')">
                        <el-select v-model="targetOperation" clearable filterable>
                          <el-option v-for="op in target.operations" :key="op.operationId" :value="op.operationId" :label="op.operationId"/>
                        </el-select>
                      </el-form-item>
                      <el-form-item v-for="side in ['source','destination']" :key="side" :label="t('businessObject.studio.'+side)">
                        <el-select :model-value="side==='source'?sourceField:targetField" clearable filterable @update:model-value="side==='source'?sourceField=$event:targetField=$event">
                          <el-option v-for="f in (side==='source'?selected:target).fields" :key="f.key" :value="f.key" :label="f.key+' · '+f.type" />
                        </el-select>
                      </el-form-item>
                    </template>
                  </el-form>
                  <el-alert v-for="issue in issues" :key="issue" :title="t('businessObject.studio.'+issue)" type="warning" show-icon :closable="false"/>
                </el-card>
                <el-card shadow="never" class="detail-section catalog-panel check-panel">
                  <template #header>
                    <div class="detail-section-heading catalog-heading">
                      <h2 class="detail-section-title">{{guide('proposalPreview')}} <el-tag type="info" size="small">JSON</el-tag></h2>
                      <el-button type="primary" plain @click="copyProposal">{{guide('copyProposal')}}</el-button>
                    </div>
                  </template>
                  <el-input class="proposal-json" type="textarea" readonly :autosize="{minRows:5,maxRows:16}"
                    :aria-label="guide('proposalPreview')" :model-value="proposalText"/>
                </el-card>
              </template>
            </div>
          </div>
        </div>
      </template>
    </TabbedDetailTemplate>
  </div>
</template>
<style scoped>
.check-panel{min-width:0;container-type:inline-size}
.proposal-json :deep(.el-textarea__inner){font-family:monospace;line-height:1.6;background:var(--el-fill-color-lighter);color:var(--el-text-color-primary)}
.capability-panel{min-width:0}
.capability-panel :deep(.el-empty){padding:var(--app-content-padding)}
.capability-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.capability-panel code + .el-tag{margin-inline-start:6px}
.catalog-object-code{max-width:100%;height:auto;min-height:var(--el-component-size-small);white-space:normal;overflow-wrap:anywhere}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code,.entry-path,.entry-api code,.catalog-readonly :deep(.el-descriptions__content){overflow-wrap:anywhere;white-space:normal}
.entry-code,.entry-api{margin-top:4px;font-size:var(--el-font-size-small)}
.entry-code{font-family:monospace;color:var(--el-text-color-regular)}
.entry-api{display:flex;align-items:baseline;gap:6px}
.entry-api code{min-width:0}
.catalog-readonly :deep(.el-descriptions__label){display:inline-block;min-width:9em}
.catalog-grant-dialog .el-form-item{margin-bottom:0}
.entry-detail{margin-bottom:var(--app-section-gap)}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.catalog-detail .journey-shell,.catalog-detail .object-studio{background:transparent}
.catalog-detail .object-studio{align-items:start;grid-template-columns:var(--app-category-width,220px) minmax(0,1fr);padding:0;gap:var(--app-section-gap)}
.catalog-detail .studio-menu{align-self:start;border:1px solid var(--el-border-color-lighter);border-radius:var(--app-card-radius);background:var(--el-bg-color);padding:var(--app-content-padding)}
.catalog-detail .studio-menu strong{padding:var(--app-content-padding);color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.catalog-detail .studio-menu strong:not(:first-child){border-top:1px solid var(--el-border-color-lighter)}
.catalog-detail .studio-menu .el-button{min-height:36px;margin:0;justify-content:flex-start;height:auto;white-space:normal;text-align:start}
.catalog-detail .studio-menu .el-button :deep(>span),.catalog-grid .el-button :deep(>span){gap:8px}
.studio-menu .el-button[aria-current=page]{background:var(--el-color-primary-light-9);color:var(--el-color-primary);font-weight:600}
.catalog-symbol{display:inline-flex;align-items:center;color:var(--el-color-primary)}
.catalog-grid.scene-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:var(--app-section-gap)}
.catalog-grid.scene-grid .task-row{padding:var(--app-content-padding);gap:8px;background:var(--el-bg-color);border:1px solid var(--el-border-color-lighter);border-radius:var(--app-card-radius);min-height:90px}
.catalog-grid .task-row b{font-size:var(--el-font-size-base);font-weight:600;color:var(--el-text-color-primary)}
.catalog-grid .task-row>div{flex-basis:150px}
.catalog-grid .task-row p{margin-top:var(--app-section-gap);font-size:var(--el-font-size-base);color:var(--el-text-color-regular)}
.catalog-grid .el-button{margin:0;white-space:normal;height:auto;min-height:var(--el-component-size)}
.catalog-counts{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:var(--app-section-gap)}
.catalog-counts .el-button{height:auto;margin:0;padding:var(--app-content-padding);text-align:start;white-space:normal}
.catalog-counts .el-button :deep(>span){width:100%;justify-content:space-between;gap:8px;overflow-wrap:anywhere}
.catalog-counts b{display:block;font-size:var(--el-font-size-extra-large);color:var(--el-color-primary);margin-bottom:4px}
.journey-shell{container-type:inline-size;display:grid;gap:var(--app-section-gap);min-width:0}
.object-studio{display:grid;gap:var(--app-section-gap)}
.studio-menu{display:flex;flex-direction:column;gap:var(--app-section-gap)}
.object-contract-sections{container-type:inline-size;display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.task-row{display:flex;flex-wrap:wrap;align-items:center;gap:var(--app-section-gap);padding:var(--app-content-padding);border-block-end:1px solid var(--el-border-color-lighter)}
.task-row>div{flex:1 1 260px;min-width:0}
.task-row p{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small);overflow-wrap:anywhere}
.object-filter-select{width:150px;max-width:100%}
@container(max-width:900px){
  .catalog-grid.scene-grid{grid-template-columns:1fr}
  .catalog-counts{grid-template-columns:repeat(2,minmax(0,1fr))}
}
@container(max-width:760px){
  .catalog-detail .object-studio{grid-template-columns:minmax(0,1fr)}
  .catalog-detail .studio-menu{flex-direction:row;flex-wrap:nowrap;overflow:auto;max-width:100%}
  .catalog-detail .studio-menu strong{display:none}
  .catalog-detail .studio-menu .el-button{flex:none;min-height:44px}
}
@container(max-width:520px){.catalog-counts{grid-template-columns:minmax(0,1fr)}}
@media(max-width:760px){.object-filter-select{width:100%}}
</style>
