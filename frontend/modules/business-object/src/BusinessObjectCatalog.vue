<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import {
  RecordAuditDetails, type RecordAudit, BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader,
  AppPagination, FloatingError, InfoHint, localizedText, setErrorFeedback,
  type ManagementColumn
} from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { governanceBucket, isTenantConfigurable, resolveGovernanceTier } from './bindingDiff';
import {
  CATALOG_CAPABILITY_ORDER,
  formatModuleLabel,
  matchesPlatformCatalogFilter,
  resolveCatalogCapabilities,
  resolveGovernanceSummary
} from './catalogSummary';
import CapabilityRegistryTable from './CapabilityRegistryTable.vue';
import ContractModelPanel from './contract/ContractModelPanel.vue';
import ContractRelationsPanel from './contract/ContractRelationsPanel.vue';
import ContractLifecyclePanel from './contract/ContractLifecyclePanel.vue';
import CatalogGovernanceTab from './catalog/CatalogGovernanceTab.vue';
import CatalogCapabilitiesTab from './catalog/CatalogCapabilitiesTab.vue';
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
 * 遵循「单一 PageHeader + 单一顶部页签」范式，各详情页签拆分至 catalog/* 与 contract/* 子组件，
 * 仅负责全量契约台账、平台级字段来源审阅、平台启停、L3 可配置对象租户开放及页面入口管控。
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
  if (searchFilters.value.tier && !tierOptions.value.includes(searchFilters.value.tier)) searchFilters.value.tier = undefined;
  if (appliedFilters.value.tier && !tierOptions.value.includes(appliedFilters.value.tier)) appliedFilters.value.tier = undefined;
  page.value = 1;
}
function applyFilters() { appliedFilters.value = { ...searchFilters.value }; page.value = 1; }
function resetFilters() { searchFilters.value = { ...emptyFilters }; applyFilters(); }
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

const capabilityTagType = (cap: CatalogCapability) =>
  cap === 'WORKFLOW' || cap === 'PRINT' ? 'primary' : cap === 'CODING' || cap === 'CREATION' || cap === 'LINK' ? 'success' : 'info';

const rowGovernance = (row: CatalogRow) => {
  const summary = resolveGovernanceSummary(row);
  return {
    ...summary,
    enabledEntries: Math.max(0, summary.totalEntryCount - summary.disabledEntryCount),
    fieldCount: Object.keys(row.fieldModel?.fields ?? {}).length
  };
};

// 详情状态
const selected = ref<Descriptor>();
const auditDetail = ref<RecordAudit>();
const detailOpen = ref(false);
const activeTab = ref<'governance' | 'model' | 'capabilities' | 'relations'>('governance');
const tenants = ref<Awaited<ReturnType<BusinessObjectApi['tenants']>>>([]);
const grants = ref<Awaited<ReturnType<BusinessObjectApi['grants']>>>([]);
const pageEditor = ref<PageRelationshipEditor>({ revision: -1, relationships: [], candidates: [] });
const governanceTabRef = ref<InstanceType<typeof CatalogGovernanceTab>>();
const capabilitiesTabRef = ref<InstanceType<typeof CatalogCapabilitiesTab>>();

const selectedCatalogRow = computed(() =>
  selected.value ? rows.value.find(row => row.descriptor.objectType === selected.value?.objectType) : undefined
);
const selectedTier = computed(() => (selectedCatalogRow.value ? resolveGovernanceTier(selectedCatalogRow.value) : 'BASIC_BUSINESS_OBJECT'));
const canGrantTenant = computed(() => (selectedCatalogRow.value ? isTenantConfigurable(selectedCatalogRow.value) : false));
const objectRelations = computed(() => selectedCatalogRow.value?.relations ?? []);
const registeredFieldCount = computed(() => Object.keys(selectedCatalogRow.value?.fieldModel?.fields ?? {}).length);
const activeGrants = computed(() => grants.value.filter(g => g.enabled));
const entryEnabled = (id: string) => pageEditor.value.relationships.some(r => r.operationId === id);
const totalEntryCount = computed(() => {
  const seen = new Set(pageEditor.value.candidates.map(item => item.operationId));
  for (const op of selected.value?.operations ?? []) {
    if (op.pageOperation) seen.add(op.operationId);
    for (const alias of op.aliases ?? []) seen.add(alias.operationId);
  }
  return seen.size;
});

const tierTagType = (row: CatalogRow) => {
  const tier = resolveGovernanceTier(row);
  return tier === 'CONFIGURABLE_BUSINESS_OBJECT' ? 'success' : tier === 'SYSTEM_RESOURCE' ? 'warning' : 'info';
};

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

async function open(object: Descriptor) {
  selected.value = object;
  activeTab.value = 'governance';
  governanceTabRef.value?.reset();
  capabilitiesTabRef.value?.reset();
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

function followReference(refItem: { type: string; contract: string }) {
  const targetRow = rows.value.find(row => row.descriptor.objectType === refItem.type);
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

async function grant(payload: { tenantId: string; enabled: boolean }) {
  if (!selected.value || !payload.tenantId) return;
  if (payload.enabled && !canGrantTenant.value) {
    ElMessage.warning(t('businessObject.boundary.grantBlocked.' + selectedTier.value));
    return;
  }
  await run(async () => {
    await props.api.grant(selected.value!.objectType, payload.tenantId, payload.enabled);
    grants.value = await props.api.grants(selected.value!.objectType);
    rows.value = await props.api.catalog();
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
          <el-button v-operation="'BusinessObject.catalog'" text @click="load">{{ t('businessObject.refresh') }}</el-button>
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

        <ManagementTable v-else :title="t('businessObject.catalogTitle')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
          <template #actions>
            <el-button v-operation="'BusinessObject.capabilities'" :loading="busy" @click="loadRegistry">{{ t('businessObject.registry.title') }}</el-button>
          </template>
          <template #titleHelp><InfoHint :content="t('businessObject.catalogBoundary')" /></template>
          <template #state="{ row }">
            <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{ t(row.enabled ? 'businessObject.enabled' : 'businessObject.disabled') }}</el-tag>
          </template>
          <template #object="{ row }">
            <el-button link type="primary" class="object-title-link" :disabled="busy" v-operation="'BusinessObject.relationships'" @click="open(row.descriptor)">
              {{ name(row.descriptor) }}
            </el-button>
          </template>
          <template #objectType="{ row }">
            <span class="object-code-inline">{{ row.descriptor.objectType }}</span>
            <span class="object-version-inline">v{{ row.descriptor.version }}</span>
          </template>
          <template #tier="{ row }">
            <el-tag class="app-status-tag" :type="tierTagType(row)">{{ t('businessObject.boundary.tiers.' + resolveGovernanceTier(row)) }}</el-tag>
          </template>
          <template #capabilities="{ row }">
            <div v-if="resolveCatalogCapabilities(row).length" class="capability-tag-list">
              <el-tag v-for="cap in resolveCatalogCapabilities(row)" :key="cap" size="small" :type="capabilityTagType(cap)" :effect="cap === 'DATA_ACCESS' ? 'plain' : 'light'">
                {{ t('businessObject.capabilityTags.' + cap) }}
              </el-tag>
            </div>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #module="{ row }"><span class="domain-module-name">{{ moduleName(row.descriptor.module) }}</span></template>
          <template #category="{ row }">
            <el-tag size="small" type="info">{{ t('businessObject.categories.' + row.descriptor.category) }}</el-tag>
          </template>
          <template #grants="{ row }">
            <template v-if="isTenantConfigurable(row)">
              <el-tag v-if="rowGovernance(row).grantCount > 0" size="small" type="success" effect="plain">
                {{ t('businessObject.listView.grantedTenants', { count: rowGovernance(row).grantCount }) }}
              </el-tag>
              <span v-else class="cell-muted">{{ t('businessObject.listView.ungrantedTenants') }}</span>
            </template>
            <template v-else-if="rowGovernance(row).grantCount > 0">
              <el-tag size="small" type="warning">{{ t('businessObject.listView.legacyGrantedTenants', { count: rowGovernance(row).grantCount }) }}</el-tag>
            </template>
            <span v-else class="cell-muted">—</span>
          </template>
          <template #entries="{ row }">
            <div class="governance-meta">
              <span>{{ t('businessObject.listView.entriesAndFields', {
                enabled: rowGovernance(row).enabledEntries,
                total: rowGovernance(row).totalEntryCount,
                fields: rowGovernance(row).fieldCount
              }) }}</span>
              <el-tag v-if="rowGovernance(row).disabledEntryCount > 0" size="small" type="warning" effect="plain">
                {{ t('businessObject.listView.disabledEntriesBadge', { count: rowGovernance(row).disabledEntryCount }) }}
              </el-tag>
            </div>
          </template>
          <template #operations="{ row }">
            <el-button link type="primary" :disabled="busy" v-operation="'BusinessObject.relationships'" @click="open(row.descriptor)">{{ t('businessObject.viewDetails') }}</el-button>
            <el-button v-operation="'BusinessObject.state'" link :type="row.enabled ? 'danger' : 'primary'" :disabled="busy" @click="activate(row)">
              {{ t(row.enabled ? 'businessObject.disable' : 'businessObject.enable') }}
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
        <PageHeader :title="name(selected)" always-show-title :back-disabled="busy" :back-label="t('businessObject.studio.back')" @back="closeDetail">
          <template #actions>
            <el-button v-if="selectedCatalogRow?.audit" link type="primary" @click="auditDetail = selectedCatalogRow?.audit">{{ t('recordAudit.view') }}</el-button>
            <el-button
              v-if="selectedCatalogRow"
              v-operation="'BusinessObject.state'"
              :type="selectedCatalogRow.enabled ? 'danger' : 'primary'"
              :plain="selectedCatalogRow.enabled"
              :loading="busy"
              @click="activate(selectedCatalogRow)"
            >
              {{ t(selectedCatalogRow.enabled ? 'businessObject.disable' : 'businessObject.enable') }}
            </el-button>
          </template>
          <template #meta>
            <el-tag effect="plain" class="catalog-object-code">{{ selected.objectType }}</el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{ t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled') }}
            </el-tag>
            <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="tierTagType(selectedCatalogRow)">
              {{ t('businessObject.boundary.tiers.' + selectedTier) }}
            </el-tag>
            <el-tag type="info" :title="t('businessObject.contractVersion')">v{{ selected.version }}</el-tag>
          </template>
        </PageHeader>
      </template>

      <template #content>
        <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
        <el-card shadow="never" class="detail-section catalog-summary-card">
          <dl class="detail-field-grid m-0">
            <div class="detail-readonly-field"><dt>{{ t('businessObject.module') }}</dt><dd>{{ moduleName(selected.module) }} <span class="cell-muted">({{ selected.module }})</span></dd></div>
            <div class="detail-readonly-field"><dt>{{ t('businessObject.category') }}</dt><dd>{{ t('businessObject.categories.' + selected.category) }}</dd></div>
            <div class="detail-readonly-field"><dt>{{ t('businessObject.boundary.registeredFields') }}</dt><dd>{{ registeredFieldCount }}</dd></div>
            <div class="detail-readonly-field"><dt>{{ t('businessObject.studio.operations') }}</dt><dd>{{ selected.operations.length }}</dd></div>
            <div class="detail-readonly-field"><dt>{{ guide('count_governance') }}</dt><dd>{{ activeGrants.length }}</dd></div>
            <div class="detail-readonly-field"><dt>{{ guide('count_pages') }}</dt><dd>{{ pageEditor.candidates.filter(e => entryEnabled(e.operationId)).length }} / {{ totalEntryCount }}</dd></div>
          </dl>
        </el-card>
      </template>

      <template #tabs>
        <el-tabs v-model="activeTab" class="detail-primary-tabs">
          <el-tab-pane name="governance" :label="t('businessObject.boundary.tabGovernance')">
            <CatalogGovernanceTab
              ref="governanceTabRef"
              :descriptor="selected"
              :selected-tier="selectedTier"
              :can-grant-tenant="canGrantTenant"
              :tenants="tenants"
              :grants="grants"
              :page-editor="pageEditor"
              :busy="busy"
              @grant="grant"
              @control-entry="controlEntry"
              @view-audit="auditDetail = $event"
            />
          </el-tab-pane>

          <el-tab-pane name="model" :label="`${t('businessObject.boundary.tabModel')} (${registeredFieldCount})`">
            <ContractModelPanel :descriptor="selected" :field-model="selectedCatalogRow?.fieldModel" />
          </el-tab-pane>

          <el-tab-pane name="capabilities" :label="`${t('businessObject.boundary.tabCapabilities')} (${selected.operations.length})`">
            <CatalogCapabilitiesTab ref="capabilitiesTabRef" :descriptor="selected" :catalog-rows="rows" />
          </el-tab-pane>

          <el-tab-pane name="relations" :label="t('businessObject.boundary.tabRelations')">
            <div class="tab-section-stack">
              <ContractRelationsPanel :descriptor="selected" :relations="objectRelations" :catalog-rows="rows" />
              <ContractLifecyclePanel :descriptor="selected" />
            </div>
          </el-tab-pane>
        </el-tabs>

        <ManagedDialog :model-value="!!auditDetail" :title="t('recordAudit.title')" @update:model-value="visible => { if (!visible) auditDetail = undefined; }">
          <RecordAuditDetails v-if="auditDetail" :audit="auditDetail" dialog />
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
.catalog-object-code{max-width:100%;height:auto;min-height:var(--el-component-size-small);white-space:normal;overflow-wrap:anywhere}
.object-filter-select{width:150px;max-width:100%}
.object-title-link{padding:0;height:auto;font-weight:600;justify-content:flex-start;text-align:left}
.object-code-inline{font-family:monospace;font-size:var(--el-font-size-small);color:var(--el-text-color-primary)}
.object-version-inline{margin-inline-start:6px;font-size:var(--el-font-size-extra-small);color:var(--el-text-color-secondary)}
.capability-tag-list,.governance-meta{display:flex;flex-wrap:wrap;align-items:center;gap:4px;min-width:0;padding-block:2px}
.domain-module-name{font-weight:500;color:var(--el-text-color-primary)}
.governance-meta,.cell-muted{font-size:var(--el-font-size-small);color:var(--el-text-color-secondary)}
@media(max-width:760px){.object-filter-select{width:100%}}
</style>
