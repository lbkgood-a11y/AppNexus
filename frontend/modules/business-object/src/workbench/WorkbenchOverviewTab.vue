<script setup lang="ts">
import { useI18n } from 'vue-i18n';
import { InfoHint, VxeColumn, VxeTable } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';

export interface ConfigurationOverviewRow {
  key: string;
  label: string;
  state: string;
  detail: string;
  mode: string;
}

export interface CapabilityOverviewInstance {
  key: string;
  reference: string;
  online?: boolean;
  status: string;
}

export interface CapabilityOverviewRow {
  operation: string;
  operationName?: string;
  service: string;
  serviceName: string;
  contract: string;
  version: number;
  field: string;
  instances: CapabilityOverviewInstance[];
}

/**
 * 租户业务配置工作台「1. 配置概览」页签视图。
 * 展示待发布/告警提示、对象实际支持的配置模块清单及操作级能力实例状态，支持一键跳转至对应配置区。
 */
const props = defineProps<{
  platformDisabled: boolean;
  queueLabels: string[];
  failedCount: number;
  failureSummary: string;
  configurationRows: ConfigurationOverviewRow[];
  configModes: string[];
  capabilityRows: CapabilityOverviewRow[];
  visibleCapabilities: CapabilityOverviewRow[];
  capabilityQuery: string;
  publishedVersion: number;
  codingLoaded: boolean;
  hasPublishedBindings: boolean;
  canConfigureCapability: (row: CapabilityOverviewRow) => boolean;
}>();

const emit = defineEmits<{
  (e: 'update:capabilityQuery', value: string): void;
  (e: 'openMode', mode: string): void;
  (e: 'configureCapability', row: CapabilityOverviewRow): void;
}>();

const { t } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const statusText = (key: string) => t('businessObject.configSummary.' + key);
const readinessText = (value: boolean | undefined) =>
  t(value === undefined ? 'businessObject.unchecked' : value ? 'businessObject.checkYes' : 'businessObject.checkNo');
</script>
<template>
  <div class="tab-section-stack">
    <el-alert v-if="platformDisabled" :title="t('businessObject.inactiveHint')" type="warning" :closable="false" />
    <el-alert
      v-if="queueLabels.length"
      :closable="false"
      type="warning"
      :title="statusText('pending') + ' · ' + queueLabels.join(' / ')"
    />
    <el-alert
      v-if="failedCount"
      :closable="false"
      type="warning"
      :title="statusText('failedItems') + ' · ' + failureSummary"
    />

    <el-card shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ statusText('details') }}
            <el-tag type="info">{{ configurationRows.length }}</el-tag>
          </h2>
        </div>
      </template>
      <VxeTable :data="configurationRows" :min-height="0" border="inner" :column-config="{ resizable: true }">
        <VxeColumn field="label" :title="t('businessObject.boundary.configModule')" min-width="160" />
        <VxeColumn :title="t('businessObject.state')" width="130">
          <template #default="{ row }">
            <el-tag
              class="app-status-tag"
              :type="['enabled', 'configured'].includes(row.state) ? 'success' : ['failed', 'modified', 'partial'].includes(row.state) ? 'warning' : 'info'"
            >
              {{ statusText(row.state) }}
            </el-tag>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.boundary.currentSummary')" min-width="260">
          <template #default="{ row }">{{ row.detail && !['failed', 'loading'].includes(row.state) ? row.detail : '—' }}</template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.operations')" width="120">
          <template #default="{ row }">
            <el-button v-if="configModes.includes(row.mode)" link type="primary" @click="emit('openMode', row.mode)">
              {{ t('businessObject.configureCapability') }}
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
            {{ t('businessObject.capabilityOverview') }}
            <el-tag type="info">{{ visibleCapabilities.length }}</el-tag>
            <InfoHint :content="t('businessObject.capabilityOverviewHint')" />
          </h2>
          <el-input
            v-if="capabilityRows.length"
            :model-value="capabilityQuery"
            class="entry-search"
            clearable
            :placeholder="guide('capabilitySearch')"
            :aria-label="guide('capabilitySearch')"
            @update:model-value="emit('update:capabilityQuery', String($event))"
          >
            <template #prefix><AppIcon name="search" :size="18" /></template>
          </el-input>
        </div>
      </template>
      <el-empty v-if="!capabilityRows.length" :description="t('businessObject.noConfigurableCapabilities')" :image-size="48" />
      <VxeTable v-else :data="visibleCapabilities" :min-height="0" border="inner" :column-config="{ resizable: true }">
        <VxeColumn :title="t('businessObject.action')" min-width="190">
          <template #default="{ row }">
            <strong v-if="row.operationName">{{ row.operationName }}</strong>
            <div class="entry-code">{{ row.operation }}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.service')" min-width="110">
          <template #default="{ row }">
            <el-tag size="small">{{ row.serviceName }}</el-tag>
            <div class="entry-code">{{ row.service }}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.contractReference')" min-width="172">
          <template #default="{ row }">
            <code>{{ row.contract }}</code>
            <el-tag type="info" size="small" :title="t('businessObject.contractVersion')">v{{ row.version }}</el-tag>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.directoryInstances')" min-width="225">
          <template #default="{ row }">
            <div v-for="item in row.instances" :key="item.key">
              {{ item.reference }}
              <el-tag v-if="row.service === 'PRINT'" :type="item.online === false ? 'warning' : 'info'">
                {{ t('businessObject.registry.renderer') }} · {{ readinessText(item.online) }}
              </el-tag>
              <el-tag v-if="row.service !== 'CODING' && item.key.startsWith('published:')" size="small" type="info">
                {{ t('businessObject.publishedVersion') }} · v{{ publishedVersion }}
              </el-tag>
              <el-tag
                class="app-status-tag"
                size="small"
                :type="item.status === 'effective' || item.status === 'published' ? 'success' : item.status === 'unavailable' ? 'warning' : 'info'"
              >
                {{ t('businessObject.capabilityBindingState.' + item.status) }}
              </el-tag>
            </div>
            <el-tag v-if="!row.instances.length" class="app-status-tag" size="small" type="info">
              {{
                t('businessObject.capabilityBindingState.' + (
                  (row.service === 'CODING' && !codingLoaded) || (row.service !== 'CODING' && !hasPublishedBindings)
                    ? 'unknown' : 'unbound'
                ))
              }}
            </el-tag>
          </template>
        </VxeColumn>
        <VxeColumn v-if="capabilityRows.some(props.canConfigureCapability)" :title="t('businessObject.operations')" min-width="120">
          <template #default="{ row }">
            <el-button v-if="props.canConfigureCapability(row)" link type="primary" @click="emit('configureCapability', row)">
              {{ t('businessObject.configureCapability') }}
            </el-button>
            <span v-else>—</span>
          </template>
        </VxeColumn>
        <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48" /></template>
      </VxeTable>
    </el-card>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.capability-panel{min-width:0;container-type:inline-size}
.capability-panel :deep(.el-empty){padding:var(--app-content-padding)}
.capability-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.capability-panel code + .el-tag{margin-inline-start:6px}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
</style>
