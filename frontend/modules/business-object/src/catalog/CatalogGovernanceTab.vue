<script setup lang="ts">
import { computed, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { AppPagination, InfoHint, ManagedDialog, VxeColumn, VxeTable, localizedText, type RecordAudit } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import type { BusinessObjectApi, Descriptor, GovernanceTier, PageRelationshipEditor } from '../index';

type TenantRow = Awaited<ReturnType<BusinessObjectApi['tenants']>>[number];
type GrantRow = Awaited<ReturnType<BusinessObjectApi['grants']>>[number];

/**
 * 平台业务对象目录「1. 治理与开放」页签视图。
 * 管理 L3 可配置对象的租户开放授权与全部已登记页面入口的平台级启停管控。
 */
const props = defineProps<{
  descriptor: Descriptor;
  selectedTier: GovernanceTier;
  canGrantTenant: boolean;
  tenants: TenantRow[];
  grants: GrantRow[];
  pageEditor: PageRelationshipEditor;
  busy: boolean;
}>();

const emit = defineEmits<{
  (e: 'grant', payload: { tenantId: string; enabled: boolean }): void;
  (e: 'controlEntry', operationId: string): void;
  (e: 'viewAudit', audit: RecordAudit): void;
}>();

const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);

const grantDialog = ref(false);
const tenant = ref('');
const entryQuery = ref('');
const entryPage = ref(1);
const entryDetail = ref<PageRelationshipEditor['candidates'][number]>();

const activeGrants = computed(() => props.grants.filter(g => g.enabled));
const grantCandidates = computed(() => {
  const granted = new Set(activeGrants.value.map(g => g.tenant_id));
  return props.tenants.filter(item => !granted.has(item.id));
});

const entryEnabled = (id: string) => props.pageEditor.relationships.some(r => r.operationId === id);

const entryRows = computed(() => {
  const q = entryQuery.value.trim().toLowerCase();
  const candidates = props.pageEditor.candidates.map(item => ({ ...item, controllable: true }));
  const seen = new Set(candidates.map(item => item.operationId));
  const declared = props.descriptor.operations.flatMap(op => [
    ...(op.pageOperation ? [{ operationId: op.operationId, compatibleOperationCode: op.operationCode, permissionCode: op.permissionCode, pageOperation: op.pageOperation, controllable: false }] : []),
    ...(op.aliases ?? []).map(a => ({ operationId: a.operationId, compatibleOperationCode: op.operationCode, permissionCode: op.permissionCode, pageOperation: a.pageOperation, controllable: false }))
  ]).filter(item => !seen.has(item.operationId));
  return [...candidates, ...declared].filter(row => !q || [
    row.operationId, row.compatibleOperationCode, row.permissionCode,
    row.pageOperation.nameZh, row.pageOperation.nameEn, row.pageOperation.pagePath,
    row.pageOperation.method, row.pageOperation.apiPath
  ].some(v => v?.toLowerCase().includes(q)));
});

function submitGrant() {
  if (!tenant.value) return;
  emit('grant', { tenantId: tenant.value, enabled: true });
  tenant.value = '';
  grantDialog.value = false;
}

/** 重置筛选与弹窗态，供父容器切换详情对象时调用。 */
function reset() {
  entryQuery.value = '';
  entryPage.value = 1;
  entryDetail.value = undefined;
  grantDialog.value = false;
  tenant.value = '';
}

defineExpose({ reset });
</script>
<template>
  <div class="tab-section-stack">
    <el-card shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ guide('count_governance') }}
            <el-tag type="info">{{ activeGrants.length }}</el-tag>
            <InfoHint :content="guide('grantHint')" />
          </h2>
          <el-button
            v-if="canGrantTenant"
            v-operation="'BusinessObject.grant'"
            type="primary"
            :disabled="busy"
            @click="tenant = ''; grantDialog = true"
          >
            <AppIcon name="add" :size="18" />{{ guide('grantTenant') }}
          </el-button>
        </div>
      </template>
      <el-alert v-if="!canGrantTenant" type="info" :closable="false" :title="t('businessObject.boundary.grantBlocked.' + selectedTier)" />
      <VxeTable v-if="activeGrants.length || canGrantTenant" :data="activeGrants" :min-height="0" border="inner" :column-config="{ resizable: true }">
        <VxeColumn :title="t('businessObject.tenant')" min-width="180">
          <template #default="{ row }">{{ tenants.find(v => v.id === row.tenant_id)?.name || row.tenant_id }}</template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.state')" min-width="100">
          <template #default><el-tag class="app-status-tag" type="success">{{ t('businessObject.enabled') }}</el-tag></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.operations')" min-width="180">
          <template #default="{ row }">
            <el-button v-if="row.audit" link type="primary" @click="emit('viewAudit', row.audit)">{{ t('recordAudit.view') }}</el-button>
            <el-button v-operation="'BusinessObject.grant'" link type="danger" :disabled="busy" @click="emit('grant', { tenantId: row.tenant_id, enabled: false })">
              {{ t('businessObject.revoke') }}
            </el-button>
          </template>
        </VxeColumn>
        <template #empty><el-empty :description="t('businessObject.empty')" :image-size="48" /></template>
      </VxeTable>
    </el-card>

    <el-card shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.pageRelations') }}
            <el-tag type="info">{{ entryRows.length }}</el-tag>
            <InfoHint :content="t('businessObject.pageRelationHint')" />
          </h2>
          <el-input v-model="entryQuery" class="entry-search" clearable :aria-label="guide('entrySearch')" :placeholder="guide('entrySearch')" @input="entryPage = 1">
            <template #prefix><AppIcon name="search" :size="18" /></template>
          </el-input>
        </div>
      </template>
      <VxeTable :data="entryRows.slice((entryPage - 1) * 10, entryPage * 10)" :min-height="0" :column-config="{ resizable: true }" border="inner">
        <VxeColumn :title="t('businessObject.pageOperation')" min-width="190">
          <template #default="{ row }">
            <strong>{{ localizedText(locale, row.pageOperation.nameZh, row.pageOperation.nameEn) }}</strong>
            <div class="entry-code">{{ row.operationId }}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="guide('entryEndpoint')" min-width="285" width="40%">
          <template #default="{ row }">
            <div class="entry-path">{{ row.pageOperation.pagePath || '—' }}</div>
            <div class="entry-api">
              <el-tag size="small">{{ row.pageOperation.method }}</el-tag>
              <code>{{ row.pageOperation.apiPath }}</code>
            </div>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.state')" min-width="100">
          <template #default="{ row }">
            <el-tag class="app-status-tag" :type="entryEnabled(row.operationId) ? 'success' : row.controllable ? 'warning' : 'info'">
              {{ entryEnabled(row.operationId) ? t('businessObject.enabled') : row.controllable ? t('businessObject.disabled') : guide('declaredOnly') }}
            </el-tag>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.operations')" min-width="170">
          <template #default="{ row }">
            <el-button link type="primary" @click="entryDetail = row">{{ guide('entryDetails') }}</el-button>
            <el-button
              v-if="row.controllable"
              v-operation="'BusinessObject.control'"
              link
              :type="entryEnabled(row.operationId) ? 'danger' : 'primary'"
              :disabled="busy"
              @click="emit('controlEntry', row.operationId)"
            >
              {{ t(entryEnabled(row.operationId) ? 'businessObject.disableEntry' : 'businessObject.enableEntry') }}
            </el-button>
          </template>
        </VxeColumn>
      </VxeTable>
      <AppPagination v-if="entryRows.length > 10" v-model:current-page="entryPage" :page-size="10" :total="entryRows.length" layout="prev, pager, next" />
    </el-card>

    <ManagedDialog
      v-if="canGrantTenant"
      v-model="grantDialog"
      :title="guide('grantTenant')"
      width="min(480px, calc(100vw - 32px))"
      :busy="busy"
      :close-on-click-modal="false"
      :close-on-press-escape="!busy"
    >
      <el-form v-if="grantCandidates.length" label-position="top" class="business-border-label-form catalog-grant-dialog" @submit.prevent>
        <el-form-item :label="t('businessObject.tenant')" required>
          <el-select v-model="tenant" filterable :disabled="busy">
            <el-option v-for="item in grantCandidates" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <el-empty v-else :description="guide('noGrantCandidates')" :image-size="64" />
      <template #footer>
        <el-button :disabled="busy" @click="grantDialog = false">{{ guide('cancelGrant') }}</el-button>
        <el-button v-if="grantCandidates.length" v-operation="'BusinessObject.grant'" type="primary" :disabled="!tenant" :loading="busy" @click="submitGrant">
          {{ t('businessObject.authorize') }}
        </el-button>
      </template>
    </ManagedDialog>

    <ManagedDialog
      :model-value="!!entryDetail"
      :title="guide('entryTitle')"
      @update:model-value="visible => { if (!visible) entryDetail = undefined; }"
    >
      <template #headerActions><InfoHint :content="t('businessObject.pageRelationHint')" /></template>
      <template v-if="entryDetail">
        <el-descriptions :column="1" class="catalog-readonly entry-detail">
          <el-descriptions-item :label="t('businessObject.pageOperation')">
            {{ localizedText(locale, entryDetail.pageOperation.nameZh, entryDetail.pageOperation.nameEn) }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.studio.operationId')">{{ entryDetail.operationId }}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.action')">{{ entryDetail.compatibleOperationCode }}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.studio.pagePath')">{{ entryDetail.pageOperation.pagePath || '—' }}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.businessEndpoint')">
            {{ entryDetail.pageOperation.method }} {{ entryDetail.pageOperation.apiPath }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.permission')">{{ entryDetail.permissionCode || '—' }}</el-descriptions-item>
        </el-descriptions>
      </template>
    </ManagedDialog>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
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
</style>
