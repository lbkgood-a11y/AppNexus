<script setup lang="ts">
import { computed, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { InfoHint, VxeColumn, VxeTable, localizedText } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { capabilityDirectory } from '../capabilityDirectory';
import ContractOperationsPanel from '../contract/ContractOperationsPanel.vue';
import ContractAccessPanel from '../contract/ContractAccessPanel.vue';
import type { CatalogRow, Descriptor } from '../index';

/**
 * 平台业务对象目录「3. 操作、权限与能力」页签视图。
 * 聚合展示对象操作列表、平台数据权限资源声明、能力目录消费映射与编码字段契约。
 */
const props = defineProps<{
  descriptor: Descriptor;
  catalogRows: CatalogRow[];
}>();

const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const capabilityQuery = ref('');

const capabilityOperations = computed(() => {
  const entries = new Map<string, { label: string; id: string }>();
  for (const op of props.descriptor.operations) {
    entries.set(op.operationCode, {
      label: localizedText(locale.value, op.nameZh, op.nameEn),
      id: op.operationId
    });
  }
  return entries;
});

const codingFieldLabels = computed(() => {
  const labels = new Map<string, string>();
  for (const field of props.descriptor.fields) {
    labels.set(field.key, localizedText(locale.value, field.nameZh, field.nameEn));
  }
  return labels;
});

const directory = computed(() => capabilityDirectory(props.catalogRows.map(row => row.descriptor)));
const capabilityRows = computed(() =>
  directory.value
    .filter(item => item.owner === props.descriptor.objectType)
    .map(item => ({
      ...item,
      operationName: capabilityOperations.value.get(item.code)?.label || '',
      serviceName: t('businessObject.guide.capabilityServices.' + item.service),
      consumers: [...new Set(directory.value
        .filter(other => other.key === item.key)
        .map(other => other.operation + ' @' + other.ownerVersion))]
    }))
);

const visibleCapabilities = computed(() => {
  const q = capabilityQuery.value.trim().toLowerCase();
  if (!q) return capabilityRows.value;
  return capabilityRows.value.filter(row =>
    [row.operationName, row.operation, row.serviceName, row.service, row.contract, ...row.consumers]
      .some(value => value.toLowerCase().includes(q))
  );
});

/** 切换查看对象时清空检索关键字。 */
function reset() {
  capabilityQuery.value = '';
}

defineExpose({ reset });
</script>
<template>
  <div class="tab-section-stack">
    <ContractOperationsPanel :descriptor="descriptor" />
    <ContractAccessPanel :descriptor="descriptor" platform />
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
            v-model="capabilityQuery"
            class="entry-search"
            clearable
            :placeholder="guide('capabilitySearch')"
            :aria-label="guide('capabilitySearch')"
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
        <VxeColumn :title="t('businessObject.directoryConsumers')" min-width="182">
          <template #default="{ row }">
            <div v-for="consumer in row.consumers" :key="consumer" class="entry-code">{{ consumer }}</div>
          </template>
        </VxeColumn>
        <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48" /></template>
      </VxeTable>
    </el-card>
    <el-card v-if="descriptor.codingFields?.length" shadow="never" class="detail-section catalog-panel capability-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{ t('businessObject.codingDeclaration') }}
            <el-tag type="info">{{ descriptor.codingFields.length }}</el-tag>
            <InfoHint :content="t('businessObject.codingDeclarationHint')" />
          </h2>
        </div>
      </template>
      <VxeTable :data="descriptor.codingFields" :min-height="0" :column-config="{ resizable: true }" border="inner">
        <VxeColumn :title="t('coding.field')" min-width="165">
          <template #default="{ row }">
            <strong v-if="codingFieldLabels.get(row.field)">{{ codingFieldLabels.get(row.field) }}</strong>
            <div class="entry-code">{{ row.field }}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.action')" min-width="220">
          <template #default="{ row }">
            <strong v-if="capabilityOperations.get(row.operationCode)?.label">{{ capabilityOperations.get(row.operationCode)?.label }}</strong>
            <div class="entry-code">{{ capabilityOperations.get(row.operationCode)?.id || descriptor.objectType + '.' + row.operationCode }}</div>
          </template>
        </VxeColumn>
        <VxeColumn field="maxLength" :title="t('businessObject.codingMaxLength')" min-width="145" align="right" />
      </VxeTable>
    </el-card>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.capability-panel{min-width:0}
.capability-panel :deep(.el-empty){padding:var(--app-content-padding)}
.capability-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.capability-panel code + .el-tag{margin-inline-start:6px}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
</style>
