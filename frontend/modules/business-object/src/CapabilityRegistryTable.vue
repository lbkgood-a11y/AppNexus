<script setup lang="ts">
import { computed } from 'vue';
import { useI18n } from 'vue-i18n';
import { InfoHint, ManagementTable, localizedText, type ManagementColumn } from '@appnexus/ui';
import type { BusinessObjectApi } from './index';

type RegistryRow = Awaited<ReturnType<BusinessObjectApi['capabilities']>>[number];

/**
 * 公共能力注册表只读表格。
 * 供平台业务对象目录与租户配置工作台复用，统一展示已注册能力、版本与消费引用并支持跳转定位。
 */
const props = defineProps<{
  rows: RegistryRow[];
  search: string;
  busy: boolean;
}>();

const emit = defineEmits<{
  (e: 'refresh'): void;
  (e: 'follow', reference: { type: string; contract: string }): void;
}>();

const { t, locale } = useI18n();

const columns = computed<ManagementColumn[]>(() => [
  { key: 'code', prop: 'code', label: t('businessObject.code'), minWidth: 160 },
  { key: 'name', label: t('businessObject.name'), minWidth: 150 },
  { key: 'owner', prop: 'owner', label: t('businessObject.module'), minWidth: 175 },
  { key: 'version', prop: 'version', label: t('businessObject.contractVersion'), width: 120 },
  { key: 'state', label: t('businessObject.registry.state'), minWidth: 130 },
  { key: 'references', label: t('businessObject.directoryConsumers'), minWidth: 280 }
]);

const filtered = computed(() => {
  const q = props.search.trim().toLowerCase();
  if (!q) return props.rows;
  return props.rows.filter(row =>
    [row.code, row.nameZh, row.nameEn, row.owner, ...row.references.flatMap(r => [r.operation, r.contract])]
      .some(value => value.toLowerCase().includes(q))
  );
});
</script>
<template>
  <ManagementTable
    :title="t('businessObject.registry.title')"
    :rows="filtered"
    :columns="columns"
    :loading="busy"
    embedded
    @refresh="emit('refresh')"
  >
    <template #titleHelp><InfoHint :content="t('businessObject.registry.hint')" /></template>
    <template #name="{ row }">{{ localizedText(locale, row.nameZh, row.nameEn) }}</template>
    <template #state="{ row }">
      <el-tag :type="row.state === 'INSTALLED' ? 'info' : 'warning'">
        {{ t('businessObject.registry.' + row.state) }}
      </el-tag>
    </template>
    <template #references="{ row }">
      <el-select
        v-if="row.references.length"
        filterable
        :placeholder="t('businessObject.directoryConsumers')"
        :model-value="undefined"
        @change="index => emit('follow', { type: row.references[index].type, contract: row.references[index].contract })"
      >
        <el-option
          v-for="(refItem, index) in row.references"
          :key="index"
          :value="index"
          :label="refItem.operation + ' @' + refItem.version + ' · ' + refItem.contract + ' @' + refItem.contractVersion"
        />
      </el-select>
      <span v-else>{{ t('businessObject.registry.unbound') }}</span>
    </template>
    <template #empty><el-empty :description="t('businessObject.empty')" /></template>
  </ManagementTable>
</template>
