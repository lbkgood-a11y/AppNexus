<script setup lang="ts">
import { useI18n } from 'vue-i18n';
import { InfoHint, VxeColumn, VxeTable } from '@appnexus/ui';
import type { Binding } from '../index';

export interface OperationImpactRow {
  trigger: string;
  revision: number;
  slot: string;
  stage: number;
  target: string;
  targetVersion: string | number;
  currentVersion?: string | number;
  status: string;
  latest?: { resultCode?: string; traceId?: string };
}

/**
 * 租户业务配置工作台「4. 运行追踪与版本」页签视图。
 * 展示当前已发布绑定快照与并行编排影响/最新追踪链路入口。
 */
defineProps<{
  publishedBindings: Binding[];
  publishedHistoryCount: number;
  impactRows: OperationImpactRow[];
}>();

const emit = defineEmits<{
  (e: 'openHistory'): void;
  (e: 'inspectImpact', traceId: string): void;
}>();

const { t } = useI18n();
</script>
<template>
  <div class="tab-section-stack">
    <el-card shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.boundary.publishedSnapshot') }}
            <InfoHint :content="t('businessObject.studio.publishHint')" />
          </h2>
          <el-button v-if="publishedHistoryCount" @click="emit('openHistory')">
            {{ t('businessObject.boundary.historyTitle') }} ({{ publishedHistoryCount }})
          </el-button>
        </div>
      </template>
      <VxeTable :data="publishedBindings" size="small" border="inner" :min-height="0">
        <VxeColumn field="name" :title="t('businessObject.bindingName')" min-width="150" />
        <VxeColumn field="operationId" :title="t('businessObject.action')" min-width="180" />
        <VxeColumn field="service" :title="t('businessObject.service')" min-width="110" />
        <VxeColumn field="definitionVersion" :title="t('businessObject.contractVersion')" width="110" />
        <template #empty><el-empty :description="t('businessObject.noBusinessBindings')" :image-size="48" /></template>
      </VxeTable>
    </el-card>

    <el-card v-if="impactRows.length" shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.impact.title') }}
            <InfoHint :content="t('businessObject.impact.hint')" />
          </h2>
        </div>
      </template>
      <VxeTable :data="impactRows" border="inner" size="small" :min-height="0">
        <VxeColumn
          v-for="key in ['trigger', 'revision', 'slot', 'stage', 'target', 'targetVersion', 'currentVersion']"
          :key="key"
          :field="key"
          :title="t('businessObject.impact.' + key)"
          min-width="125"
        />
        <VxeColumn :title="t('businessObject.state')" min-width="150">
          <template #default="{ row }">
            <el-tag :type="row.status === 'compatible' ? 'info' : 'warning'">
              {{ t('businessObject.impact.' + row.status) }}
            </el-tag>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.impact.latest')" min-width="170">
          <template #default="{ row }">
            <span>{{ row.latest?.resultCode ?? '—' }}</span>
            <el-button
              v-if="row.latest?.traceId"
              v-operation="'BusinessObject.traceOperations'"
              link
              type="primary"
              @click="emit('inspectImpact', row.latest.traceId)"
            >
              {{ t('businessObject.parallel.trace') }}
            </el-button>
          </template>
        </VxeColumn>
      </VxeTable>
    </el-card>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
</style>
