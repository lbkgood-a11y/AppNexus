<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn, InfoHint, localizedText } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import { declaredOutcomes } from '../declaredOutcomes';
import type { Descriptor } from '../index';

/** 只读生命周期终态回执面板；不推断未声明状态机转换。 */
const props = defineProps<{ descriptor: Descriptor }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const lifecycleQuery = ref('');

watch(() => props.descriptor.objectType, () => { lifecycleQuery.value = ''; });

const transitions = computed(() => declaredOutcomes(props.descriptor));
const lifecycleRows = computed(() => {
  const operations = new Map(props.descriptor.operations.map(op => [op.operationId, op]));
  const query = lifecycleQuery.value.trim().toLowerCase();
  return transitions.value.map(row => {
    const operation = operations.get(row.operation);
    const label = localizedText(locale.value, operation?.nameZh, operation?.nameEn);
    return { ...row, label };
  }).filter(row => !query || [row.label, row.operation, row.reference, row.result,
    row.state === '—' ? guide('stateMissing') : row.state
  ].some(value => value?.toLowerCase().includes(query)));
});
</script>
<template>
  <el-card shadow="never" class="detail-section catalog-panel lifecycle-panel">
    <template #header>
      <div class="detail-section-heading catalog-heading">
        <h2 class="detail-section-title">
          {{guide('lifecycleOutcomes')}}
          <el-tag type="info">{{lifecycleRows.length}}</el-tag>
          <InfoHint :content="t('businessObject.studio.lifecycleHint')"/>
        </h2>
        <el-input v-if="transitions.length" v-model="lifecycleQuery" class="entry-search" clearable
          :placeholder="guide('lifecycleSearch')" :aria-label="guide('lifecycleSearch')">
          <template #prefix><AppIcon name="search" :size="18"/></template>
        </el-input>
      </div>
    </template>
    <el-empty v-if="!transitions.length" :description="guide('noOutcomes')" :image-size="48"/>
    <VxeTable v-else :data="lifecycleRows" :min-height="0" border="inner" :column-config="{resizable:true}">
      <VxeColumn :title="t('businessObject.studio.operation')" min-width="198">
        <template #default="{row}">
          <strong v-if="row.label">{{row.label}}</strong>
          <div class="entry-code">{{row.operation}}</div>
        </template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.studio.reference')" min-width="196">
        <template #default="{row}"><code>{{row.reference || '—'}}</code></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.studio.result')" min-width="120">
        <template #default="{row}"><el-tag size="small" type="info">{{row.result}}</el-tag></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.studio.state')" min-width="118">
        <template #default="{row}">
          <el-tag v-if="row.state && row.state !== '—'" size="small">{{row.state}}</el-tag>
          <el-text v-else type="info">{{guide('stateMissing')}}</el-text>
        </template>
      </VxeColumn>
      <template #empty>
        <el-empty :description="guide('noMatchingOutcomes')" :image-size="48"/>
      </template>
    </VxeTable>
  </el-card>
</template>
<style scoped>
.lifecycle-panel{min-width:0}
.lifecycle-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.lifecycle-panel :deep(.el-empty){padding:var(--app-content-padding)}
.lifecycle-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.lifecycle-panel .el-tag{max-width:100%;height:auto;min-height:20px;white-space:normal;overflow-wrap:anywhere}
.catalog-heading{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
</style>
