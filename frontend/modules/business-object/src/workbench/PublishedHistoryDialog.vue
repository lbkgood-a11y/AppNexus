<script setup lang="ts">
import { useI18n } from 'vue-i18n';
import { ManagedDialog, VxeColumn, VxeTable } from '@appnexus/ui';
import type { RecordAudit } from '@appnexus/ui';
import type { PublishedSnapshot } from '../index';

/**
 * 租户绑定历史版本快照弹窗。
 * 只读展示最近不可变发布快照并支持将兼容版本恢复为草稿，不修改既有发布指针。
 */
defineProps<{
  modelValue: boolean;
  history: PublishedSnapshot[];
  busy: boolean;
}>();

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void;
  (e: 'viewAudit', audit: RecordAudit): void;
  (e: 'restore', snapshot: PublishedSnapshot): void;
}>();

const { t } = useI18n();
</script>
<template>
  <ManagedDialog
    :model-value="modelValue"
    :title="t('businessObject.boundary.historyTitle')"
    width="min(780px, calc(100vw - 32px))"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert type="info" :closable="false" :title="t('businessObject.boundary.historyHint')" class="mb-2" />
    <el-empty v-if="!history.length" :description="t('businessObject.boundary.noHistory')" :image-size="48" />
    <VxeTable v-else :data="history" :min-height="0" border="inner" :column-config="{ resizable: true }">
      <VxeColumn :title="t('businessObject.publishedVersion')" width="110">
        <template #default="{ row }"><strong>v{{ row.version }}</strong></template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.contractVersion')" width="120">
        <template #default="{ row }">v{{ row.descriptorVersion }}</template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.state')" min-width="120">
        <template #default="{ row }">
          <el-tag class="app-status-tag" :type="row.compatible ? 'success' : 'warning'">
            {{ t(row.compatible ? 'businessObject.boundary.compatible' : 'businessObject.boundary.incompatible') }}
          </el-tag>
        </template>
      </VxeColumn>
      <VxeColumn :title="t('businessObject.boundary.bindingCount')" width="100" align="right">
        <template #default="{ row }">{{ row.bindings.length }}</template>
      </VxeColumn>
      <VxeColumn field="createdAt" :title="t('businessObject.boundary.publishedAt')" min-width="170" />
      <VxeColumn :title="t('businessObject.operations')" min-width="220">
        <template #default="{ row }">
          <el-button v-if="row.audit" link type="primary" @click="emit('viewAudit', row.audit)">
            {{ t('recordAudit.view') }}
          </el-button>
          <el-button link type="primary" :disabled="!row.compatible || busy" @click="emit('restore', row)">
            {{ t('businessObject.boundary.restoreDraft') }}
          </el-button>
        </template>
      </VxeColumn>
    </VxeTable>
  </ManagedDialog>
</template>
