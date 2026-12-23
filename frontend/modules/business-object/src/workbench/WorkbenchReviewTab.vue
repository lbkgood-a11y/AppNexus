<script setup lang="ts">
import { useI18n } from 'vue-i18n';
import { InfoHint, VxeColumn, VxeTable } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { checkStatus, type CheckStatus } from '../readiness';
import type { BindingDiffRow } from '../bindingDiff';
import type { BusinessObjectApi } from '../index';

type CheckItem = Awaited<ReturnType<BusinessObjectApi['readiness']>>[number];

export interface ReleaseQueueJob {
  label: string;
  codes: string[];
  valid: boolean;
}

export interface ReadinessRow {
  operationCode: string;
  name: string;
  enabled: CheckStatus;
  connected: CheckStatus;
  published: CheckStatus;
  configurable: boolean;
}

/**
 * 租户业务配置工作台「3. 检查与发布」页签视图。
 * 展示待原子发布队列、草稿变更对照、操作级就绪检查矩阵以及外部服务实时依赖诊断。
 */
defineProps<{
  allowed?: (code: string) => boolean;
  queue: ReleaseQueueJob[];
  reviewItems: { key: string; label: string }[];
  receipt: string[];
  changedDiffRows: BindingDiffRow[];
  checks: CheckItem[];
  readinessRows: ReadinessRow[];
  dependencyChecks: CheckItem[];
  failedCount: number;
  checkTotal: number;
  checkExcluded: number;
  checkLabel: string;
  busy: boolean;
}>();

const emit = defineEmits<{
  (e: 'openMode', key: string): void;
  (e: 'inspectReadiness'): void;
  (e: 'configureOperation', operationCode: string): void;
}>();

const { t } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const tr = (key: string) => t('businessObject.journey.' + key);
const statusText = (key: string) => t('businessObject.configSummary.' + key);

function checkTone(status: CheckStatus) {
  if (status === 'PASSED') return 'success';
  if (status === 'FAILED') return 'danger';
  return status === 'PENDING_CONFIGURATION' ? 'warning' : 'info';
}
</script>
<template>
  <div class="tab-section-stack">
    <el-card v-if="queue.length || reviewItems.length || receipt.length" shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.boundary.releaseQueue') }}
            <el-tag type="info">{{ queue.length }}</el-tag>
            <InfoHint :content="tr('reviewHint')" />
          </h2>
        </div>
      </template>
      <div v-for="job in queue" :key="job.codes[0]" class="task-row">
        <strong>{{ job.label }}</strong>
        <el-tag v-for="code in job.codes" :key="code" :type="allowed?.(code) ? 'success' : 'danger'">
          {{ allowed?.(code) ? '✓' : '×' }} {{ code }}
        </el-tag>
        <span v-if="!job.valid">{{ tr('fixDraft') }}</span>
      </div>
      <p v-for="line in receipt" :key="line" class="muted-note">{{ line }}</p>
      <div v-for="item in reviewItems" :key="item.key + item.label" class="task-row">
        <div>{{ guide(item.key) }} · {{ item.label }}</div>
        <el-button link type="primary" @click="emit('openMode', item.key)">{{ tr('locate') }}</el-button>
      </div>
    </el-card>

    <el-card v-if="changedDiffRows.length" shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.boundary.draftDiff') }}
            <el-tag type="warning">{{ changedDiffRows.length }}</el-tag>
          </h2>
        </div>
      </template>
      <VxeTable :data="changedDiffRows" :min-height="0" border="inner" :column-config="{ resizable: true }">
        <VxeColumn :title="t('businessObject.boundary.diffChange')" width="100">
          <template #default="{ row }">
            <el-tag class="app-status-tag" :type="row.status === 'added' ? 'success' : row.status === 'removed' ? 'danger' : 'warning'">
              {{ t('businessObject.boundary.diffStatus.' + row.status) }}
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
            {{ guide('readinessTitle') }}
            <el-tag class="app-status-tag" :type="failedCount ? 'warning' : checkTotal ? 'success' : 'info'">{{ checkLabel }}</el-tag>
            <el-tag v-if="checkExcluded" class="app-status-tag" type="info">
              {{ t('businessObject.configSummary.excluded', { count: checkExcluded }) }}
            </el-tag>
          </h2>
          <el-button v-operation="'BusinessObject.readiness'" type="primary" :loading="busy" @click="emit('inspectReadiness')">
            <AppIcon name="refresh" :size="16" />{{ t('businessObject.checkReadiness') }}
          </el-button>
        </div>
      </template>
      <VxeTable v-if="checks.length" :min-height="0" :column-config="{ resizable: true }" :data="readinessRows" border="inner">
        <VxeColumn field="name" :title="t('businessObject.businessOperation')" min-width="180" />
        <VxeColumn
          v-for="column in [{ key: 'enabled', label: 'platformEnabled' }, { key: 'connected', label: 'pageConnected' }, { key: 'published', label: 'executionPublished' }]"
          :key="column.key"
          :title="t('businessObject.' + column.label)"
          min-width="135"
        >
          <template #default="{ row }">
            <el-tag class="app-status-tag" :type="checkTone(row[column.key])">{{ statusText(row[column.key]) }}</el-tag>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.operations')" width="110">
          <template #default="{ row }">
            <el-button v-if="row.configurable && row.published !== 'PASSED'" link type="primary" @click="emit('configureOperation', row.operationCode)">
              {{ tr('locate') }}
            </el-button>
            <span v-else>—</span>
          </template>
        </VxeColumn>
      </VxeTable>
      <el-empty v-else :description="guide('noReadiness')" :image-size="48" />
    </el-card>

    <el-card v-if="dependencyChecks.length" shadow="never" class="detail-section catalog-panel check-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.dependencyChecks') }}
            <el-tag type="info">{{ dependencyChecks.length }}</el-tag>
          </h2>
        </div>
      </template>
      <VxeTable :min-height="0" :data="dependencyChecks" :column-config="{ resizable: true }" border="inner">
        <VxeColumn field="operationCode" :title="t('businessObject.action')" min-width="130" />
        <VxeColumn :title="t('businessObject.checkItem')" min-width="160">
          <template #default="{ row }">{{ t('businessObject.checks.' + row.code) }}</template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.state')" min-width="150">
          <template #default="{ row }">
            <el-tag class="app-status-tag" :type="checkTone(checkStatus(row))">{{ statusText(checkStatus(row)) }}</el-tag>
            <div v-if="row.category === 'LIVE'" class="relation-note">{{ t('businessObject.liveHint') }}</div>
          </template>
        </VxeColumn>
        <VxeColumn field="target" :title="t('businessObject.checkTarget')" min-width="160" />
      </VxeTable>
    </el-card>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.check-panel{min-width:0;container-type:inline-size}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.task-row{display:flex;flex-wrap:wrap;align-items:center;gap:var(--app-section-gap);padding:var(--app-content-padding);border-block-end:1px solid var(--el-border-color-lighter)}
.task-row>div{flex:1 1 260px;min-width:0}
.relation-note,.muted-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
</style>
