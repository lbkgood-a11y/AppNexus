<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import type { Descriptor } from '../index';

/** 只读业务对象数据模型面板；仅展示代码声明的事实字段元数据，不读取业务记录值。 */
const props = defineProps<{ descriptor: Descriptor }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const fieldFilter = ref('');

watch(() => props.descriptor.objectType, () => { fieldFilter.value = ''; });

const modelFields = computed(() => {
  const fields = props.descriptor.fields ?? [];
  const query = fieldFilter.value.trim().toLowerCase();
  if (!query) return fields;
  return fields.filter(field => [field.nameZh, field.nameEn, field.key, field.type, field.unit]
    .some(value => value?.toLowerCase().includes(query)));
});
</script>
<template>
  <el-card shadow="never" class="detail-section catalog-panel model-panel">
    <template #header>
      <div class="detail-section-heading catalog-heading">
        <h2 class="detail-section-title">{{t('businessObject.objectFactFields')}} <el-tag type="info">{{modelFields.length}}</el-tag></h2>
        <el-input v-if="descriptor.fields.length" v-model="fieldFilter" class="entry-search" clearable
          :placeholder="guide('modelSearch')" :aria-label="guide('modelSearch')">
          <template #prefix><AppIcon name="search" :size="18"/></template>
        </el-input>
      </div>
    </template>
    <el-empty v-if="!descriptor.fields.length" :description="t('businessObject.noObjectFields')" :image-size="48"/>
    <VxeTable v-else :data="modelFields" :min-height="0" border="inner" :column-config="{resizable:true}">
      <VxeColumn :title="guide('modelFieldName')" min-width="150">
        <template #default="{row}"><strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.accessFieldKey')" min-width="180">
        <template #default="{row}"><code>{{row.key}}</code></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.fieldType')" min-width="125">
        <template #default="{row}"><el-tag size="small">{{row.type}}</el-tag></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.unit')" min-width="90">
        <template #default="{row}">{{row.unit || '—'}}</template>
      </VxeColumn>
      <template #empty>
        <el-empty :description="guide('noMatchingFields')" :image-size="48"/>
      </template>
    </VxeTable>
  </el-card>
</template>
<style scoped>
.model-panel{min-width:0}
.model-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.model-panel :deep(.el-empty){padding:var(--app-content-padding)}
.model-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.model-panel .el-tag{max-width:100%;height:auto;min-height:20px;white-space:normal;overflow-wrap:anywhere}
.catalog-heading{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
</style>
