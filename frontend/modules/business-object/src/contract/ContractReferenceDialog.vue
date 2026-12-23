<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { ManagedDialog, VxeTable, VxeColumn, localizedText } from '@appnexus/ui';
import ContractModelPanel from './ContractModelPanel.vue';
import ContractAccessPanel from './ContractAccessPanel.vue';
import ContractOperationsPanel from './ContractOperationsPanel.vue';
import ContractRelationsPanel from './ContractRelationsPanel.vue';
import ContractLifecyclePanel from './ContractLifecyclePanel.vue';
import type { CatalogRow, Descriptor, ObjectRelation } from '../index';

/**
 * 租户业务配置工作台的按需契约参考弹窗（遵循全站 UI 规范，使用 ManagedDialog 而非 Drawer）。
 * 集中收纳研发与契约元数据，不挤占租户主配置导航，同时方便配置条件和映射时随时查阅。
 */
const props = defineProps<{
  modelValue: boolean;
  descriptor: Descriptor;
  relations: ObjectRelation[];
  catalogRows: CatalogRow[];
  initialTab?: string;
}>();
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>();
const { t, locale } = useI18n();
const activeTab = ref(resolveTab(props.initialTab));

function resolveTab(requested?: string) {
  if (requested && requested !== 'model') return requested;
  return props.descriptor.fields?.length ? 'model' : 'operations';
}

watch(() => props.initialTab, value => { if (value) activeTab.value = resolveTab(value); });
watch(() => props.modelValue, open => { if (open) activeTab.value = resolveTab(props.initialTab); });

const entries = computed(() => props.descriptor.operations.flatMap(op => [
  ...(op.pageOperation ? [{ operationId: op.operationId, ...op.pageOperation }] : []),
  ...(op.aliases ?? []).map(a => ({ operationId: a.operationId, ...a.pageOperation }))
]));

const objectTitle = computed(() => localizedText(locale.value, props.descriptor.nameZh, props.descriptor.nameEn));
</script>
<template>
  <ManagedDialog :model-value="modelValue" :title="t('businessObject.boundary.contractReference') + ' · ' + objectTitle"
    width="min(1040px, calc(100vw - 32px))" @update:model-value="emit('update:modelValue', $event)">
    <el-tabs v-model="activeTab" class="contract-reference-tabs">
      <el-tab-pane name="model" :label="t('businessObject.studio.model')">
        <ContractModelPanel :descriptor="descriptor" />
      </el-tab-pane>
      <el-tab-pane name="operations" :label="t('businessObject.studio.operations')">
        <ContractOperationsPanel :descriptor="descriptor" />
      </el-tab-pane>
      <el-tab-pane name="dataAccess" :label="t('businessObject.studio.dataAccess')">
        <ContractAccessPanel :descriptor="descriptor" />
      </el-tab-pane>
      <el-tab-pane name="relations" :label="t('businessObject.studio.relations')">
        <ContractRelationsPanel :descriptor="descriptor" :relations="relations" :catalog-rows="catalogRows" />
      </el-tab-pane>
      <el-tab-pane name="lifecycle" :label="t('businessObject.studio.lifecycle')">
        <ContractLifecyclePanel :descriptor="descriptor" />
      </el-tab-pane>
      <el-tab-pane name="pages" :label="t('businessObject.studio.pages')">
        <VxeTable :data="entries" border="inner" size="small" :min-height="0" :column-config="{resizable:true}">
          <VxeColumn v-for="key in ['operationId','pagePath','method','apiPath']" :key="key" :field="key"
            :title="t('businessObject.studio.'+key)" min-width="140"/>
        </VxeTable>
      </el-tab-pane>
    </el-tabs>
  </ManagedDialog>
</template>
<style scoped>
.contract-reference-tabs :deep(.el-tabs__content){padding-top:var(--app-section-gap)}
</style>
