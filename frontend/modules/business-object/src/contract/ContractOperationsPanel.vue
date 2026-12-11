<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import type { Descriptor } from '../index';

/** 只读操作与交互契约面板；展示全部声明操作、触发来源、权限码及展开后的专业能力协议。 */
const props = defineProps<{ descriptor: Descriptor }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const contractQuery = ref('');

watch(() => props.descriptor.objectType, () => { contractQuery.value = ''; });

const contractRows = computed(() => {
  const query = contractQuery.value.trim().toLowerCase();
  return props.descriptor.operations.filter(row => !query || [
    row.nameZh, row.nameEn, row.operationCode, row.operationId, row.permissionCode,
    row.interaction.code, row.interaction.trigger, t('businessObject.triggers.' + row.interaction.trigger),
    ...row.interaction.capabilities.flatMap(cap => [cap.service, cap.reference, cap.purpose, cap.dataContract])
  ].some(value => value?.toLowerCase().includes(query)));
});

function contractInputKeys(fields: unknown[]): string {
  const keys = fields.map(field => typeof field === 'object' && field && 'key' in field ? String((field as { key: unknown }).key) : '').filter(Boolean);
  return keys.length ? keys.join(', ') : '—';
}
</script>
<template>
  <el-card shadow="never" class="detail-section catalog-panel contract-panel">
    <template #header>
      <div class="detail-section-heading catalog-heading">
        <h2 class="detail-section-title">{{t('businessObject.interactions')}} <el-tag type="info">{{contractRows.length}}</el-tag></h2>
        <el-input v-model="contractQuery" class="entry-search" clearable
          :aria-label="guide('contractSearch')" :placeholder="guide('contractSearch')">
          <template #prefix><AppIcon name="search" :size="18"/></template>
        </el-input>
      </div>
    </template>
    <VxeTable :data="contractRows" border="inner" :min-height="0" :column-config="{resizable:true}">
      <VxeColumn type="expand" width="42">
        <template #content="{row}">
          <div class="contract-capabilities">
            <p v-if="!row.interaction.capabilities.length" class="object-empty-note">{{guide('noContractCapabilities')}}</p>
            <el-descriptions v-for="(capability,index) in row.interaction.capabilities" :key="index"
              :title="t('businessObject.services.'+capability.service)" :column="1" size="small" border>
              <el-descriptions-item :label="t('businessObject.completion')">{{t('businessObject.completions.'+capability.completion)}}</el-descriptions-item>
              <el-descriptions-item :label="t('businessObject.reference')"><code>{{capability.reference || '—'}}</code></el-descriptions-item>
              <el-descriptions-item :label="t('businessObject.purpose')">{{capability.purpose || '—'}}</el-descriptions-item>
              <el-descriptions-item :label="t('workflow.tabs.contracts')">
                <code>{{capability.dataContract || '—'}}</code>
                <el-tag v-if="capability.dataVersion != null" size="small" type="info">v{{capability.dataVersion}}</el-tag>
              </el-descriptions-item>
              <el-descriptions-item :label="t('businessObject.inputs')"><code>{{contractInputKeys(capability.fields)}}</code></el-descriptions-item>
              <el-descriptions-item :label="t('businessObject.outcomes')"><code>{{capability.outcomes.join(', ') || '—'}}</code></el-descriptions-item>
            </el-descriptions>
          </div>
        </template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.action')" min-width="145">
        <template #default="{row}">
          <strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong>
          <div class="entry-code">{{row.operationCode}}</div>
        </template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.interoperationCode')" min-width="175">
        <template #default="{row}">
          <code>{{row.interaction.code}}</code>
          <el-tag size="small" type="info" :title="t('businessObject.contractVersion')">v{{row.interaction.version}}</el-tag>
        </template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.trigger')" min-width="110">
        <template #default="{row}"><el-tag size="small">{{t('businessObject.triggers.'+row.interaction.trigger)}}</el-tag></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.permission')" min-width="184">
        <template #default="{row}"><code>{{row.permissionCode || '—'}}</code></template>
      </VxeColumn>
    </VxeTable>
  </el-card>
</template>
<style scoped>
.contract-panel{min-width:0}
.contract-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.contract-panel code,.contract-capabilities :deep(.el-descriptions__content){white-space:normal;overflow-wrap:anywhere;color:var(--el-text-color-regular)}
.contract-panel code + .el-tag{margin-inline-start:6px}
.contract-capabilities{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,350px),1fr));gap:var(--app-section-gap);padding:var(--app-content-padding);background:var(--el-fill-color-lighter);align-items:start}
.contract-capabilities :deep(.el-descriptions){min-width:0}
.contract-capabilities :deep(.el-descriptions__table){table-layout:fixed}
.contract-capabilities :deep(.el-descriptions__label){width:110px;white-space:normal}
.contract-capabilities :deep(.el-descriptions__header){margin-bottom:var(--app-section-gap)}
.catalog-heading{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
.object-empty-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
</style>
