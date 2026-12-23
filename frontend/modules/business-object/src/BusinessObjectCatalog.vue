<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  RecordAuditDetails, type RecordAudit, BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader,
  VxeTable, VxeColumn, AppPagination, FloatingError, InfoHint, localizedText, setErrorFeedback,
  type ManagementColumn
} from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { capabilityDirectory } from './capabilityDirectory';
import { governanceBucket, isTenantConfigurable, resolveGovernanceTier } from './bindingDiff';
import {
  CATALOG_CAPABILITY_ORDER,
  formatModuleLabel,
  matchesPlatformCatalogFilter,
  resolveCatalogCapabilities,
  resolveGovernanceSummary
} from './catalogSummary';
import ContractModelPanel from './contract/ContractModelPanel.vue';
import ContractAccessPanel from './contract/ContractAccessPanel.vue';
import ContractOperationsPanel from './contract/ContractOperationsPanel.vue';
import ContractRelationsPanel from './contract/ContractRelationsPanel.vue';
import ContractLifecyclePanel from './contract/ContractLifecyclePanel.vue';
import type {
  BusinessObjectApi,
  CatalogCapability,
  CatalogRow,
  Descriptor,
  GovernanceTier,
  PageRelationshipEditor
} from './index';

/**
 * 平台业务对象目录与治理工作台。
 * 遵循「单一 PageHeader + 单一顶部页签」范式，仅负责全量契约台账、平台级字段来源审阅、
 * 平台启停、L3 可配置对象租户开放及页面入口管控，不读取租户业务草稿或业务原文。
 */
const props = defineProps<{ api: BusinessObjectApi; errorText: (e: unknown) => string }>();
const { t, te, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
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

const bucket = ref<'business' | 'system' | 'all'>('business');
const emptyFilters = {
  keyword: '',
  tier: undefined as GovernanceTier | undefined,
  module: undefined as string | undefined,
  capability: undefined as CatalogCapability | undefined,
  category: undefined as Descriptor['category'] | undefined,
  state: undefined as 'enabled' | 'disabled' | undefined
};
const searchFilters = ref({ ...emptyFilters });
const appliedFilters = ref({ ...emptyFilters });
const states = ['enabled', 'disabled'] as const;

const bucketRows = computed(() =>
  bucket.value === 'all' ? rows.value : rows.value.filter(row => governanceBucket(row) === bucket.value)
);
const tierOptions = computed<GovernanceTier[]>(() => {
  if (bucket.value === 'system') return [];
  if (bucket.value === 'business') return ['CONFIGURABLE_BUSINESS_OBJECT', 'BASIC_BUSINESS_OBJECT'];
  return ['CONFIGURABLE_BUSINESS_OBJECT', 'BASIC_BUSINESS_OBJECT', 'SYSTEM_RESOURCE'];
});
const moduleOptions = computed(() =>
  [...new Set(bucketRows.value.map(row => row.descriptor.module))]
    .map(code => ({ code, label: moduleName(code) }))
    .sort((a, b) => a.label.localeCompare(b.label))
);
const capabilityOptions = computed(() => {
  const present = new Set<CatalogCapability>();
  for (const row of bucketRows.value) {
    for (const cap of resolveCatalogCapabilities(row)) present.add(cap);
  }
  return CATALOG_CAPABILITY_ORDER.filter(cap => present.has(cap));
});
const categories = computed(() => [...new Set(bucketRows.value.map(row => row.descriptor.category))].sort());
const bucketCounts = computed(() => ({
  business: rows.value.filter(row => governanceBucket(row) === 'business').length,
  system: rows.value.filter(row => governanceBucket(row) === 'system').length,
  all: rows.value.length
}));

const filtered = computed(() =>
  rows.value.filter(row => matchesPlatformCatalogFilter(
    row,
    { bucket: bucket.value, ...appliedFilters.value },
    moduleName(row.descriptor.module)
  ))
);

function changeBucket(next: string | number) {
  bucket.value = String(next) as 'business' | 'system' | 'all';
  if (searchFilters.value.tier && !tierOptions.value.includes(searchFilters.value.tier)) {
    searchFilters.value.tier = undefined;
  }
  if (appliedFilters.value.tier && !tierOptions.value.includes(appliedFilters.value.tier)) {
    appliedFilters.value.tier = undefined;
  }
  page.value = 1;
}
function applyFilters() {
  appliedFilters.value = { ...searchFilters.value };
  page.value = 1;
}
function resetFilters() {
  searchFilters.value = { ...emptyFilters };
  applyFilters();
}
const paged = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value));

const columns = computed<ManagementColumn[]>(() => [
  { key: 'state', label: t('businessObject.state'), width: 84 },
  { key: 'object', label: t('businessObject.listView.objectColumn'), minWidth: 148 },
  { key: 'objectType', label: t('businessObject.listView.codeVersionColumn'), minWidth: 168 },
  { key: 'tier', label: t('businessObject.boundary.tier'), minWidth: 128 },
  { key: 'capabilities', label: t('businessObject.listView.capabilityColumn'), minWidth: 184, showOverflow: false },
  { key: 'module', label: t('businessObject.module'), minWidth: 112 },
  { key: 'category', label: t('businessObject.category'), width: 96 },
  { key: 'grants', label: t('businessObject.listView.grantColumn'), minWidth: 126, showOverflow: false },
  { key: 'entries', label: t('businessObject.listView.entryFieldColumn'), minWidth: 156, showOverflow: false },
  { key: 'operations', label: t('businessObject.operations'), minWidth: 136, fixed: 'right' }
]);

const capabilityTagType = (cap: CatalogCapability) => {
  if (cap === 'WORKFLOW' || cap === 'PRINT') return 'primary';
  if (cap === 'CODING' || cap === 'CREATION' || cap === 'LINK') return 'success';
  return 'info';
};
const rowGovernance = (row: CatalogRow) => {
  const summary = resolveGovernanceSummary(row);
  const enabledEntries = Math.max(0, summary.totalEntryCount - summary.disabledEntryCount);
  return {
    ...summary,
    enabledEntries,
    fieldCount: Object.keys(row.fieldModel?.fields ?? {}).length
  };
};

// 详情状态（4 个清晰的一级顶部页签）
const selected = ref<Descriptor>();
/** 只读展示当前授权响应内的审计块，不发起账号查询。 */
const auditDetail = ref<RecordAudit>();
const detailOpen = ref(false);
const activeTab = ref<'governance' | 'model' | 'capabilities' | 'relations'>('governance');
const tenants = ref<Awaited<ReturnType<BusinessObjectApi['tenants']>>>([]);
const grants = ref<Awaited<ReturnType<BusinessObjectApi['grants']>>>([]);
const tenant = ref('');
const grantDialog = ref(false);
const pageEditor = ref<PageRelationshipEditor>({ revision: -1, relationships: [], candidates: [] });
const entryQuery = ref('');
const entryPage = ref(1);
const entryDetail = ref<PageRelationshipEditor['candidates'][number]>();
const capabilityQuery = ref('');

const selectedCatalogRow = computed(() =>
  selected.value ? rows.value.find(row => row.descriptor.objectType === selected.value?.objectType) : undefined
);
const selectedTier = computed(() => (selectedCatalogRow.value ? resolveGovernanceTier(selectedCatalogRow.value) : 'BASIC_BUSINESS_OBJECT'));
const canGrantTenant = computed(() => (selectedCatalogRow.value ? isTenantConfigurable(selectedCatalogRow.value) : false));
const objectRelations = computed(() => selectedCatalogRow.value?.relations ?? []);
const registeredFieldCount = computed(() =>
  Object.keys(selectedCatalogRow.value?.fieldModel?.fields ?? {}).length
);

const activeGrants = computed(() => grants.value.filter(g => g.enabled));
const grantCandidates = computed(() => {
  const granted = new Set(activeGrants.value.map(g => g.tenant_id));
  return tenants.value.filter(item => !granted.has(item.id));
});

const entryEnabled = (id: string) => pageEditor.value.relationships.some(r => r.operationId === id);
const entryRows = computed(() => {
  const q = entryQuery.value.trim().toLowerCase();
  const candidates = pageEditor.value.candidates.map(item => ({ ...item, controllable: true }));
  const seen = new Set(candidates.map(item => item.operationId));
  const declared = (selected.value?.operations ?? []).flatMap(op => [
    ...(op.pageOperation ? [{ operationId: op.operationId, compatibleOperationCode: op.operationCode, permissionCode: op.permissionCode, pageOperation: op.pageOperation, controllable: false }] : []),
    ...(op.aliases ?? []).map(a => ({ operationId: a.operationId, compatibleOperationCode: op.operationCode, permissionCode: op.permissionCode, pageOperation: a.pageOperation, controllable: false }))
  ]).filter(item => !seen.has(item.operationId));
  return [...candidates, ...declared].filter(row => !q || [
    row.operationId, row.compatibleOperationCode, row.permissionCode,
    row.pageOperation.nameZh, row.pageOperation.nameEn, row.pageOperation.pagePath,
    row.pageOperation.method, row.pageOperation.apiPath
  ].some(v => v?.toLowerCase().includes(q)));
});

const capabilityOperations = computed(() => {
  const entries = new Map<string, { label: string; id: string }>();
  for (const op of selected.value?.operations ?? []) {
    entries.set(op.operationCode, {
      label: localizedText(locale.value, op.nameZh, op.nameEn),
      id: op.operationId
    });
  }
  return entries;
});
const codingFieldLabels = computed(() => {
  const labels = new Map<string, string>();
  for (const field of selected.value?.fields ?? []) {
    labels.set(field.key, localizedText(locale.value, field.nameZh, field.nameEn));
  }
  return labels;
});
const directory = computed(() => capabilityDirectory(rows.value.map(row => row.descriptor)));
const capabilityRows = computed(() => {
  if (!selected.value) return [];
  return directory.value
    .filter(item => item.owner === selected.value?.objectType)
    .map(item => ({
      ...item,
      operationName: capabilityOperations.value.get(item.code)?.label || '',
      serviceName: t('businessObject.guide.capabilityServices.' + item.service),
      consumers: [...new Set(directory.value
        .filter(other => other.key === item.key)
        .map(other => other.operation + ' @' + other.ownerVersion))]
    }));
});
const visibleCapabilities = computed(() => {
  const q = capabilityQuery.value.trim().toLowerCase();
  if (!q) return capabilityRows.value;
  return capabilityRows.value.filter(row =>
    [row.operationName, row.operation, row.serviceName, row.service, row.contract, ...row.consumers]
      .some(value => value.toLowerCase().includes(q))
  );
});

const tierTagType = (row: CatalogRow) => {
  const tier = resolveGovernanceTier(row);
  if (tier === 'CONFIGURABLE_BUSINESS_OBJECT') return 'success';
  if (tier === 'SYSTEM_RESOURCE') return 'warning';
  return 'info';
};

async function run(action: () => Promise<void>) {
  busy.value = true;
  error.value = '';
  try { await action(); }
  catch (e) { await setErrorFeedback(error, props.errorText(e)); }
  finally { busy.value = false; }
}

async function load() {
  loading.value = true;
  error.value = '';
  try { rows.value = await props.api.catalog(); }
  catch (e) { await setErrorFeedback(error, props.errorText(e)); }
  finally { loading.value = false; }
}

async function loadRegistry() {
  registryRows.value = [];
  await run(async () => {
    registryRows.value = await props.api.capabilities();
    registryOpen.value = true;
  });
}

async function open(object: Descriptor) {
  selected.value = object;
  activeTab.value = 'governance';
  entryQuery.value = '';
  entryPage.value = 1;
  entryDetail.value = undefined;
  capabilityQuery.value = '';
  detailOpen.value = true;
  await run(async () => {
    const [grantRows, tenantRows, relationEditor] = await Promise.all([
      props.api.grants(object.objectType),
      props.api.tenants(),
      props.api.pageRelationships(object.objectType)
    ]);
    grants.value = grantRows;
    tenants.value = tenantRows;
    pageEditor.value = relationEditor;
  });
}

function followReference(type: string) {
  const targetRow = rows.value.find(row => row.descriptor.objectType === type);
  if (!targetRow) return;
  registryOpen.value = false;
  void open(targetRow.descriptor).then(() => { activeTab.value = 'capabilities'; });
}

async function activate(row: CatalogRow) {
  const targetEnabled = !row.enabled;
  try {
    await ElMessageBox.confirm(
      t(targetEnabled ? 'businessObject.enableConfirm' : 'businessObject.disableConfirm', { name: name(row.descriptor) }),
      t(targetEnabled ? 'businessObject.enable' : 'businessObject.disable'),
      { type: targetEnabled ? 'info' : 'warning' }
    );
  } catch { return; }
  await run(async () => {
    await props.api.activate(row.descriptor.objectType, row.revision, targetEnabled);
    await load();
    ElMessage.success(t('businessObject.saved'));
  });
}

async function grant(tenantId: string, enabled: boolean) {
  if (!selected.value || !tenantId) return;
  if (enabled && !canGrantTenant.value) {
    ElMessage.warning(t('businessObject.boundary.grantBlocked.' + selectedTier.value));
    return;
  }
  await run(async () => {
    await props.api.grant(selected.value!.objectType, tenantId, enabled);
    grants.value = await props.api.grants(selected.value!.objectType);
    rows.value = await props.api.catalog();
    tenant.value = '';
    grantDialog.value = false;
    ElMessage.success(t('businessObject.saved'));
  });
}

async function controlEntry(operationId: string) {
  if (!selected.value) return;
  const enabled = !entryEnabled(operationId);
  let reason = '';
  try {
    const prompt = await ElMessageBox.prompt(
      t('businessObject.controlReasonPrompt'),
      t(enabled ? 'businessObject.enableEntry' : 'businessObject.disableEntry'),
      {
        inputPlaceholder: t('businessObject.controlReasonPlaceholder'),
        inputValidator: v => v?.trim() && v.trim().length <= 200 ? true : t('businessObject.controlReasonRequired'),
        confirmButtonText: t('businessObject.confirm'),
        cancelButtonText: t('businessObject.cancel')
      }
    );
    reason = prompt.value.trim();
  } catch { return; }
  await run(async () => {
    pageEditor.value = await props.api.controlPage(selected.value!.objectType, pageEditor.value.revision, operationId, enabled, reason);
    rows.value = await props.api.catalog();
    ElMessage.success(t('businessObject.saved'));
  });
}

function closeDetail() {
  if (busy.value) return;
  detailOpen.value = false;
}

onMounted(load);
</script>
<template>
  <div class="management-page">
    <BusinessWorkspace v-if="!detailOpen || !selected" :title="t('businessObject.catalogTitle')">
      <template v-if="!registryOpen" #navigation>
        <el-tabs :model-value="bucket" class="catalog-scope-tabs" @tab-change="changeBucket">
          <el-tab-pane name="business" :label="`${t('businessObject.boundary.bucketBusiness')} (${bucketCounts.business})`" />
          <el-tab-pane name="system" :label="`${t('businessObject.boundary.bucketSystem')} (${bucketCounts.system})`" />
          <el-tab-pane name="all" :label="`${t('businessObject.boundary.bucketAll')} (${bucketCounts.all})`" />
        </el-tabs>
      </template>
      <template #feedback>
        <FloatingError v-if="error && !detailOpen" :title="error" scope="error" type="error" :closable="false">
          <el-button v-operation="'BusinessObject.catalog'" text @click="load">{{t('businessObject.refresh')}}</el-button>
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
            <el-form-item v-if="tierOptions.length" :label="t('businessObject.boundary.tier')">
              <el-select v-model="searchFilters.tier" class="object-filter-select" clearable :placeholder="t('businessObject.listView.allTiers')">
                <el-option v-for="tier in tierOptions" :key="tier" :label="t('businessObject.boundary.tiers.' + tier)" :value="tier" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.module')">
              <el-select v-model="searchFilters.module" class="object-filter-select" clearable filterable :placeholder="t('businessObject.listView.allModules')">
                <el-option v-for="item in moduleOptions" :key="item.code" :label="item.label" :value="item.code" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('businessObject.listView.capabilityColumn')">
              <el-select v-model="searchFilters.capability" class="object-filter-select" clearable :placeholder="t('businessObject.listView.allCapabilities')">
                <el-option v-for="cap in capabilityOptions" :key="cap" :label="t('businessObject.capabilityTags.' + cap)" :value="cap" />
              </el-select>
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
          <template #titleHelp><InfoHint :content="t('businessObject.registry.hint')" /></template>
          <template #name="{row}">{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</template>
          <template #state="{row}"><el-tag :type="row.state==='INSTALLED' ? 'info' : 'warning'">{{t('businessObject.registry.' + row.state)}}</el-tag></template>
          <template #references="{row}">
            <el-select v-if="row.references.length" filterable :placeholder="t('businessObject.directoryConsumers')"
              :model-value="undefined" @change="index => followReference(row.references[index].type)">
              <el-option v-for="(ref,index) in row.references" :key="index" :value="index"
                :label="ref.operation + ' @' + ref.version + ' · ' + ref.contract + ' @' + ref.contractVersion" />
            </el-select>
            <span v-else>{{t('businessObject.registry.unbound')}}</span>
          </template>
          <template #empty><el-empty :description="t('businessObject.empty')" /></template>
        </ManagementTable>

        <ManagementTable v-else :title="t('businessObject.catalogTitle')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
          <template #actions>
            <el-button v-operation="'BusinessObject.capabilities'" :loading="busy" @click="loadRegistry">{{t('businessObject.registry.title')}}</el-button>
          </template>
          <template #titleHelp><InfoHint :content="t('businessObject.catalogBoundary')" /></template>
          <template #state="{row}">
            <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{t(row.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}</el-tag>
          </template>
          <template #object="{row}">
            <el-button link type="primary" class="object-title-link" :disabled="busy" v-operation="'BusinessObject.relationships'" @click="open(row.descriptor)">
              {{name(row.descriptor)}}
            </el-button>
          </template>
          <template #objectType="{row}">
            <span class="object-code-inline">{{row.descriptor.objectType}}</span>
            <span class="object-version-inline">v{{row.descriptor.version}}</span>
          </template>
          <template #tier="{row}">
            <el-tag class="app-status-tag" :type="tierTagType(row)">{{t('businessObject.boundary.tiers.' + resolveGovernanceTier(row))}}</el-tag>
          </template>
          <template #capabilities="{row}">
            <div v-if="resolveCatalogCapabilities(row).length" class="capability-tag-list">
              <el-tag v-for="cap in resolveCatalogCapabilities(row)" :key="cap" size="small"
                :type="capabilityTagType(cap)" :effect="cap === 'DATA_ACCESS' ? 'plain' : 'light'">
                {{t('businessObject.capabilityTags.' + cap)}}
              </el-tag>
            </div>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #module="{row}">
            <span class="domain-module-name">{{moduleName(row.descriptor.module)}}</span>
          </template>
          <template #category="{row}">
            <el-tag size="small" type="info">{{t('businessObject.categories.' + row.descriptor.category)}}</el-tag>
          </template>
          <template #grants="{row}">
            <template v-if="isTenantConfigurable(row)">
              <el-tag v-if="rowGovernance(row).grantCount > 0" size="small" type="success" effect="plain">
                {{t('businessObject.listView.grantedTenants', { count: rowGovernance(row).grantCount })}}
              </el-tag>
              <span v-else class="cell-muted">{{t('businessObject.listView.ungrantedTenants')}}</span>
            </template>
            <template v-else-if="rowGovernance(row).grantCount > 0">
              <el-tag size="small" type="warning">
                {{t('businessObject.listView.legacyGrantedTenants', { count: rowGovernance(row).grantCount })}}
              </el-tag>
            </template>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #entries="{row}">
            <div class="governance-meta">
              <span>{{t('businessObject.listView.entriesAndFields', {
                enabled: rowGovernance(row).enabledEntries,
                total: rowGovernance(row).totalEntryCount,
                fields: rowGovernance(row).fieldCount
              })}}</span>
              <el-tag v-if="rowGovernance(row).disabledEntryCount > 0" size="small" type="warning" effect="plain">
                {{t('businessObject.listView.disabledEntriesBadge', { count: rowGovernance(row).disabledEntryCount })}}
              </el-tag>
            </div>
          </template>
          <template #operations="{row}">
            <el-button link type="primary" :disabled="busy" v-operation="'BusinessObject.relationships'" @click="open(row.descriptor)">{{t('businessObject.viewDetails')}}</el-button>
            <el-button v-operation="'BusinessObject.state'" link :type="row.enabled ? 'danger' : 'primary'" :disabled="busy" @click="activate(row)">
              {{t(row.enabled ? 'businessObject.disable' : 'businessObject.enable')}}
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
        <PageHeader :title="name(selected)" always-show-title :back-disabled="busy" :back-label="t('businessObject.studio.back')" @back="closeDetail">
          <template #actions>
            <el-button v-if="selectedCatalogRow?.audit" link type="primary" @click="auditDetail=selectedCatalogRow?.audit">{{t('recordAudit.view')}}</el-button>
            <el-button v-if="selectedCatalogRow" v-operation="'BusinessObject.state'"
              :type="selectedCatalogRow.enabled ? 'danger' : 'primary'" :plain="selectedCatalogRow.enabled"
              :loading="busy" @click="activate(selectedCatalogRow)">
              {{t(selectedCatalogRow.enabled ? 'businessObject.disable' : 'businessObject.enable')}}
            </el-button>
          </template>
          <template #meta>
            <el-tag effect="plain" class="catalog-object-code">{{selected.objectType}}</el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
            </el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="tierTagType(selectedCatalogRow)">
              {{t('businessObject.boundary.tiers.' + selectedTier)}}
            </el-tag>
            <el-tag type="info" :title="t('businessObject.contractVersion')">v{{selected.version}}</el-tag>
          </template>
        </PageHeader>
      </template>

      <template #content>
        <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />

        <el-card shadow="never" class="detail-section catalog-summary-card">
          <dl class="detail-field-grid m-0">
            <div class="detail-readonly-field"><dt>{{t('businessObject.module')}}</dt><dd>{{moduleName(selected.module)}} <span class="cell-muted">({{selected.module}})</span></dd></div>
            <div class="detail-readonly-field"><dt>{{t('businessObject.category')}}</dt><dd>{{t('businessObject.categories.' + selected.category)}}</dd></div>
            <div class="detail-readonly-field"><dt>{{t('businessObject.boundary.registeredFields')}}</dt><dd>{{registeredFieldCount}}</dd></div>
            <div class="detail-readonly-field"><dt>{{t('businessObject.studio.operations')}}</dt><dd>{{selected.operations.length}}</dd></div>
            <div class="detail-readonly-field"><dt>{{guide('count_governance')}}</dt><dd>{{activeGrants.length}}</dd></div>
            <div class="detail-readonly-field"><dt>{{guide('count_pages')}}</dt><dd>{{pageEditor.candidates.filter(e => entryEnabled(e.operationId)).length}} / {{entryRows.length}}</dd></div>
          </dl>
        </el-card>
      </template>

      <template #tabs>
        <el-tabs v-model="activeTab" class="detail-primary-tabs">
          <!-- 1. 治理与开放（默认首屏） -->
          <el-tab-pane name="governance" :label="t('businessObject.boundary.tabGovernance')">
            <div class="tab-section-stack">
              <el-card shadow="never" class="detail-section catalog-panel">
                <template #header>
                  <div class="detail-section-heading catalog-heading">
                    <h2 class="detail-section-title">
                      {{guide('count_governance')}}
                      <el-tag type="info">{{activeGrants.length}}</el-tag>
                      <InfoHint :content="guide('grantHint')" />
                    </h2>
                    <el-button v-if="canGrantTenant" v-operation="'BusinessObject.grant'" type="primary" :disabled="busy" @click="tenant='';grantDialog=true">
                      <AppIcon name="add" :size="18"/>{{guide('grantTenant')}}
                    </el-button>
                  </div>
                </template>
                <el-alert v-if="!canGrantTenant" type="info" :closable="false" :title="t('businessObject.boundary.grantBlocked.' + selectedTier)" />
                <VxeTable v-if="activeGrants.length || canGrantTenant" :data="activeGrants" :min-height="0" border="inner" :column-config="{resizable:true}">
                  <VxeColumn :title="t('businessObject.tenant')" min-width="180">
                    <template #default="{row}">{{tenants.find(v => v.id === row.tenant_id)?.name || row.tenant_id}}</template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.state')" min-width="100">
                    <template #default><el-tag class="app-status-tag" type="success">{{t('businessObject.enabled')}}</el-tag></template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.operations')" min-width="180">
                    <template #default="{row}">
                      <el-button v-if="row.audit" link type="primary" @click="auditDetail=row.audit">{{t('recordAudit.view')}}</el-button>
                      <el-button v-operation="'BusinessObject.grant'" link type="danger" :disabled="busy" @click="grant(row.tenant_id,false)">{{t('businessObject.revoke')}}</el-button>
                    </template>
                  </VxeColumn>
                  <template #empty><el-empty :description="t('businessObject.empty')" :image-size="48" /></template>
                </VxeTable>
              </el-card>

              <el-card shadow="never" class="detail-section catalog-panel">
                <template #header>
                  <div class="detail-section-heading catalog-heading">
                    <h2 class="detail-section-title">
                      {{t('businessObject.pageRelations')}}
                      <el-tag type="info">{{entryRows.length}}</el-tag>
                      <InfoHint :content="t('businessObject.pageRelationHint')" />
                    </h2>
                    <el-input v-model="entryQuery" class="entry-search" clearable :aria-label="guide('entrySearch')" :placeholder="guide('entrySearch')" @input="entryPage=1">
                      <template #prefix><AppIcon name="search" :size="18"/></template>
                    </el-input>
                  </div>
                </template>
                <VxeTable :data="entryRows.slice((entryPage-1)*10, entryPage*10)" :min-height="0" :column-config="{resizable:true}" border="inner">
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
                      <el-button v-if="row.controllable" v-operation="'BusinessObject.control'" link :type="entryEnabled(row.operationId) ? 'danger' : 'primary'" :disabled="busy" @click="controlEntry(row.operationId)">
                        {{t(entryEnabled(row.operationId) ? 'businessObject.disableEntry' : 'businessObject.enableEntry')}}
                      </el-button>
                    </template>
                  </VxeColumn>
                </VxeTable>
                <AppPagination v-if="entryRows.length > 10" v-model:current-page="entryPage" :page-size="10" :total="entryRows.length" layout="prev, pager, next" />
              </el-card>
            </div>
          </el-tab-pane>

          <!-- 2. 字段与数据模型（全量 fieldModel + 事实字段） -->
          <el-tab-pane name="model" :label="`${t('businessObject.boundary.tabModel')} (${registeredFieldCount})`">
            <ContractModelPanel :descriptor="selected" :field-model="selectedCatalogRow?.fieldModel" />
          </el-tab-pane>

          <!-- 3. 操作、权限与能力 -->
          <el-tab-pane name="capabilities" :label="`${t('businessObject.boundary.tabCapabilities')} (${selected.operations.length})`">
            <div class="tab-section-stack">
              <ContractOperationsPanel :descriptor="selected" />
              <ContractAccessPanel :descriptor="selected" platform />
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
                  <VxeColumn :title="t('businessObject.directoryConsumers')" min-width="182">
                    <template #default="{row}">
                      <div v-for="consumer in row.consumers" :key="consumer" class="entry-code">{{consumer}}</div>
                    </template>
                  </VxeColumn>
                  <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48" /></template>
                </VxeTable>
              </el-card>
              <el-card v-if="selected.codingFields?.length" shadow="never" class="detail-section catalog-panel capability-panel">
                <template #header>
                  <div class="detail-section-heading catalog-heading">
                    <h2 class="detail-section-title">
                      {{t('businessObject.codingDeclaration')}}
                      <el-tag type="info">{{selected.codingFields.length}}</el-tag>
                      <InfoHint :content="t('businessObject.codingDeclarationHint')" />
                    </h2>
                  </div>
                </template>
                <VxeTable :data="selected.codingFields" :min-height="0" :column-config="{resizable:true}" border="inner">
                  <VxeColumn :title="t('coding.field')" min-width="165">
                    <template #default="{row}">
                      <strong v-if="codingFieldLabels.get(row.field)">{{codingFieldLabels.get(row.field)}}</strong>
                      <div class="entry-code">{{row.field}}</div>
                    </template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.action')" min-width="220">
                    <template #default="{row}">
                      <strong v-if="capabilityOperations.get(row.operationCode)?.label">{{capabilityOperations.get(row.operationCode)?.label}}</strong>
                      <div class="entry-code">{{capabilityOperations.get(row.operationCode)?.id || selected.objectType + '.' + row.operationCode}}</div>
                    </template>
                  </VxeColumn>
                  <VxeColumn field="maxLength" :title="t('businessObject.codingMaxLength')" min-width="145" align="right" />
                </VxeTable>
              </el-card>
            </div>
          </el-tab-pane>

          <!-- 4. 对象关系与生命周期 -->
          <el-tab-pane name="relations" :label="t('businessObject.boundary.tabRelations')">
            <div class="tab-section-stack">
              <ContractRelationsPanel :descriptor="selected" :relations="objectRelations" :catalog-rows="rows" />
              <ContractLifecyclePanel :descriptor="selected" />
            </div>
          </el-tab-pane>
        </el-tabs>

        <ManagedDialog :model-value="!!auditDetail" :title="t('recordAudit.title')" @update:model-value="visible => { if (!visible) auditDetail=undefined }">
          <RecordAuditDetails v-if="auditDetail" :audit="auditDetail" dialog />
        </ManagedDialog>
        <ManagedDialog v-if="canGrantTenant" v-model="grantDialog" :title="guide('grantTenant')" width="min(480px, calc(100vw - 32px))" :busy="busy" :close-on-click-modal="false" :close-on-press-escape="!busy">
          <el-form v-if="grantCandidates.length" label-position="top" class="business-border-label-form catalog-grant-dialog" @submit.prevent>
            <el-form-item :label="t('businessObject.tenant')" required>
              <el-select v-model="tenant" filterable :disabled="busy">
                <el-option v-for="item in grantCandidates" :key="item.id" :label="item.name" :value="item.id" />
              </el-select>
            </el-form-item>
          </el-form>
          <el-empty v-else :description="guide('noGrantCandidates')" :image-size="64" />
          <template #footer>
            <el-button :disabled="busy" @click="grantDialog=false">{{guide('cancelGrant')}}</el-button>
            <el-button v-if="grantCandidates.length" v-operation="'BusinessObject.grant'" type="primary" :disabled="!tenant" :loading="busy" @click="grant(tenant,true)">{{t('businessObject.authorize')}}</el-button>
          </template>
        </ManagedDialog>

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
    </TabbedDetailTemplate>
  </div>
</template>
<style scoped>
.catalog-scope-tabs :deep(.el-tabs__header){margin:0}
.catalog-scope-tabs :deep(.el-tabs__item){height:44px}
.catalog-scope-tabs :deep(.el-tabs__content){display:none}
.catalog-summary-card :deep(.el-card__body){padding:var(--app-content-padding)}
.detail-primary-tabs :deep(.el-tabs__header){margin-bottom:var(--app-section-gap)}
.detail-primary-tabs :deep(.el-tabs__item){height:44px}
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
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
.object-filter-select{width:150px;max-width:100%}
.object-title-link{padding:0;height:auto;font-weight:600;justify-content:flex-start;text-align:left}
.object-code-inline{font-family:monospace;font-size:var(--el-font-size-small);color:var(--el-text-color-primary)}
.object-version-inline{margin-inline-start:6px;font-size:var(--el-font-size-extra-small);color:var(--el-text-color-secondary)}
.capability-tag-list,.governance-meta{display:flex;flex-wrap:wrap;align-items:center;gap:4px;min-width:0;padding-block:2px}
.domain-module-name{font-weight:500;color:var(--el-text-color-primary)}
.governance-meta,.cell-muted{font-size:var(--el-font-size-small);color:var(--el-text-color-secondary)}
@media(max-width:760px){.object-filter-select{width:100%}}
</style>
