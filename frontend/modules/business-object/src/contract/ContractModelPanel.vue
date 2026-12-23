<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn, AppPagination, InfoHint, localizedText } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import type { Descriptor, ObjectFieldModel } from '../index';

/**
 * 只读业务对象字段与数据模型面板。
 * 平台侧展示完整 fieldModel（持久化物理表列来源 + 各操作读写上限）与业务事实字段；
 * 租户侧仅展示受控声明的业务决策事实字段，不暴露内部物理表结构。
 */
const props = defineProps<{ descriptor: Descriptor; fieldModel?: ObjectFieldModel }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);

const modelSearch = ref('');
const modelPage = ref(1);
const modelSize = ref(20);
const opSearch = ref('');
const factFilter = ref('');

watch(() => props.descriptor.objectType, () => {
  modelSearch.value = '';
  modelPage.value = 1;
  opSearch.value = '';
  factFilter.value = '';
});

const registeredFields = computed(() => {
  if (!props.fieldModel) return [];
  const q = modelSearch.value.trim().toLowerCase();
  return Object.entries(props.fieldModel.fields)
    .map(([key, meta]) => ({ key, type: meta.type, source: meta.source }))
    .filter(item => !q || [item.key, item.type, item.source].some(v => v.toLowerCase().includes(q)));
});
const pagedRegisteredFields = computed(() =>
  registeredFields.value.slice((modelPage.value - 1) * modelSize.value, modelPage.value * modelSize.value)
);

const operationNameMap = computed(() => {
  const map = new Map<string, string>();
  for (const op of props.descriptor.operations) {
    map.set(op.operationCode, localizedText(locale.value, op.nameZh, op.nameEn));
  }
  return map;
});

const operationAccessRows = computed(() => {
  if (!props.fieldModel) return [];
  const q = opSearch.value.trim().toLowerCase();
  return Object.entries(props.fieldModel.operations)
    .map(([operationCode, access]) => ({
      operationCode,
      operationName: operationNameMap.value.get(operationCode) || operationCode,
      readable: [...access.readable].sort(),
      writable: [...access.writable].sort()
    }))
    .filter(row => !q || [row.operationCode, row.operationName, ...row.readable, ...row.writable]
      .some(v => v.toLowerCase().includes(q)));
});

const factFields = computed(() => {
  const fields = props.descriptor.fields ?? [];
  const query = factFilter.value.trim().toLowerCase();
  if (!query) return fields;
  return fields.filter(field => [field.nameZh, field.nameEn, field.key, field.type, field.unit]
    .some(value => value?.toLowerCase().includes(query)));
});
</script>
<template>
  <div class="model-panel-stack">
    <!-- 1. 平台级全量字段来源台账（fieldModel.fields） -->
    <el-card v-if="fieldModel" shadow="never" class="detail-section catalog-panel model-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{t('businessObject.boundary.registeredFields')}}
            <el-tag type="info">{{registeredFields.length}}</el-tag>
            <InfoHint :content="t('businessObject.boundary.registeredFieldsHint')" />
          </h2>
          <el-input v-model="modelSearch" class="entry-search" clearable
            :placeholder="t('businessObject.boundary.registeredFieldsSearch')"
            :aria-label="t('businessObject.boundary.registeredFieldsSearch')"
            @input="modelPage = 1">
            <template #prefix><AppIcon name="search" :size="18"/></template>
          </el-input>
        </div>
      </template>
      <VxeTable :data="pagedRegisteredFields" :min-height="0" border="inner" :column-config="{resizable:true}">
        <VxeColumn :title="t('businessObject.accessFieldKey')" min-width="220">
          <template #default="{row}"><code>{{row.key}}</code></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.fieldType')" width="130">
          <template #default="{row}"><el-tag size="small">{{row.type}}</el-tag></template>
        </VxeColumn>
        <VxeColumn field="source" :title="t('businessObject.boundary.fieldSource')" min-width="320" />
        <template #empty>
          <el-empty :description="guide('noMatchingFields')" :image-size="48"/>
        </template>
      </VxeTable>
      <AppPagination v-if="registeredFields.length > modelSize" v-model:current-page="modelPage"
        v-model:page-size="modelSize" :total="registeredFields.length" layout="total, sizes, prev, pager, next"
        @size-change="modelPage = 1" />
    </el-card>

    <!-- 2. 平台级操作读写字段白名单（fieldModel.operations） -->
    <el-card v-if="fieldModel" shadow="never" class="detail-section catalog-panel model-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{t('businessObject.boundary.operationFieldLimits')}}
            <el-tag type="info">{{operationAccessRows.length}}</el-tag>
          </h2>
          <el-input v-model="opSearch" class="entry-search" clearable
            :placeholder="t('businessObject.boundary.operationFieldSearch')"
            :aria-label="t('businessObject.boundary.operationFieldSearch')">
            <template #prefix><AppIcon name="search" :size="18"/></template>
          </el-input>
        </div>
      </template>
      <VxeTable :data="operationAccessRows" :min-height="0" border="inner" :column-config="{resizable:true}">
        <VxeColumn :title="t('businessObject.action')" min-width="200">
          <template #default="{row}">
            <strong>{{row.operationName}}</strong>
            <div class="entry-code">{{descriptor.objectType}}.{{row.operationCode}}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.boundary.writableFields')" min-width="240">
          <template #default="{row}">
            <div v-if="row.writable.length" class="field-tag-list">
              <el-tag v-for="key in row.writable.slice(0, 8)" :key="key" size="small" type="warning">{{key}}</el-tag>
              <el-tag v-if="row.writable.length > 8" size="small" type="info">+{{row.writable.length - 8}}</el-tag>
            </div>
            <span v-else class="muted-text">—</span>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.boundary.readableFields')" min-width="260">
          <template #default="{row}">
            <div v-if="row.readable.length" class="field-tag-list">
              <el-tag v-for="key in row.readable.slice(0, 8)" :key="key" size="small" type="info">{{key}}</el-tag>
              <el-tag v-if="row.readable.length > 8" size="small" type="info">+{{row.readable.length - 8}}</el-tag>
            </div>
            <span v-else class="muted-text">—</span>
          </template>
        </VxeColumn>
        <template #empty>
          <el-empty :description="guide('noMatchingFields')" :image-size="48"/>
        </template>
      </VxeTable>
    </el-card>

    <!-- 3. 业务决策事实字段（descriptor.fields；供条件路由与能力契约引用） -->
    <el-card shadow="never" class="detail-section catalog-panel model-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">
            {{t('businessObject.objectFactFields')}}
            <el-tag type="info">{{factFields.length}}</el-tag>
            <InfoHint :content="t('businessObject.boundary.factFieldsHint')" />
          </h2>
          <el-input v-if="descriptor.fields.length" v-model="factFilter" class="entry-search" clearable
            :placeholder="guide('modelSearch')" :aria-label="guide('modelSearch')">
            <template #prefix><AppIcon name="search" :size="18"/></template>
          </el-input>
        </div>
      </template>
      <p v-if="!descriptor.fields.length && fieldModel" class="muted-note">{{t('businessObject.noObjectFields')}}</p>
      <el-empty v-else-if="!descriptor.fields.length" :description="t('businessObject.noObjectFields')" :image-size="48"/>
      <VxeTable v-else :data="factFields" :min-height="0" border="inner" :column-config="{resizable:true}">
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
  </div>
</template>
<style scoped>
.model-panel-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.model-panel{min-width:0}
.model-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.model-panel :deep(.el-empty){padding:var(--app-content-padding)}
.model-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.model-panel .el-tag{max-width:100%;height:auto;min-height:20px;white-space:normal;overflow-wrap:anywhere}
.catalog-heading{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere}
.field-tag-list{display:flex;flex-wrap:wrap;gap:4px}
.muted-text,.muted-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
</style>
