<script setup lang="ts">
import { computed } from 'vue';
import { useI18n } from 'vue-i18n';
import type { FormInstance } from 'element-plus';
import { InfoHint, VxeColumn, VxeTable, localizedText } from '@appnexus/ui';
import { hasPageOperation, pageOperations, selectPageOperation } from '../pageOperation';
import type { Binding, BusinessObjectApi, Descriptor } from '../index';
import type { BindingDiffRow } from '../bindingDiff';

type WorkflowOption = Awaited<ReturnType<BusinessObjectApi['workflows']>>[number];
type PrintSceneOption = Awaited<ReturnType<BusinessObjectApi['scenes']>>[number];

/**
 * 租户策略绑定草稿编辑器。
 * 管理绑定工具条、草稿差异对照卡片及每条绑定的表单校验、条件规则与工作流/打印场景选择。
 */
const props = defineProps<{
  descriptor: Descriptor;
  bindings: Binding[];
  publishedVersion: number;
  busy: boolean;
  onlyWorkflow: boolean;
  focusedCapability?: { operation: string; service: 'WORKFLOW' | 'PRINT'; label: string; bindingIds: Set<string> };
  changedDiffRows: BindingDiffRow[];
  showDiffPanel: boolean;
  workflows: Record<string, WorkflowOption[]>;
  printScenes: Record<string, PrintSceneOption[]>;
}>();

const emit = defineEmits<{
  (e: 'update:showDiffPanel', value: boolean): void;
  (e: 'clearFocus'): void;
  (e: 'reload'): void;
  (e: 'addBinding'): void;
  (e: 'refreshWorkflows', code: string): void;
  (e: 'createWorkflow', code: string): void;
}>();

const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);
const statusText = (key: string) => t('businessObject.configSummary.' + key);

const bindable = computed(() => pageOperations(props.descriptor));
const bindingForms = new Map<string, FormInstance>();

function bindForm(id: string, form: unknown) {
  if (form) bindingForms.set(id, form as FormInstance);
  else bindingForms.delete(id);
}

const bindingRules = computed(() => ({
  name: [{ required: true, whitespace: true, max: 100, message: t('businessObject.required'), trigger: 'blur' }],
  operationId: [{ required: true, message: t('businessObject.selectPageOperation'), trigger: 'change' }],
  definitionId: [{ required: true, message: t('businessObject.required'), trigger: 'change' }]
}));

const operationAction = (d: Descriptor, key: string) => pageOperations(d).find(a => a.operationId === key);
const workflowLabel = (w: { id: string; version: number; name: string }) => `${w.name} (${w.id} v${w.version})`;
const operators = (fieldKey: string) =>
  props.descriptor.fields.find(f => f.key === fieldKey)?.type === 'NUMBER'
    ? ['EQ', 'NE', 'GT', 'GE', 'LT', 'LE'] : ['EQ', 'NE'];

function changeService(b: Binding) {
  if (b.service !== 'WORKFLOW') { b.definitionId = null; b.definitionVersion = 0; }
  if (b.service !== 'PRINT') b.sceneCode = null;
}

function workflowSelect(b: Binding, value: string) {
  const split = value.lastIndexOf(':');
  b.definitionId = value.slice(0, split);
  b.definitionVersion = Number(value.slice(split + 1));
}

/** 校验全部已挂载的绑定表单，供父容器保存或发布前调用。 */
async function validateAll(): Promise<boolean> {
  for (const b of props.bindings) {
    const form = bindingForms.get(b.id);
    if (form) {
      try { await form.validate(); } catch { return false; }
    }
  }
  return true;
}

defineExpose({ validateAll });
</script>
<template>
  <div class="tab-section-stack">
    <div class="object-config-toolbar">
      <el-tag type="info">
        {{ t('businessObject.publishedVersion') }} · {{ publishedVersion > 0 ? 'v' + publishedVersion : statusText('unpublished') }}
      </el-tag>
      <el-tag v-if="focusedCapability" closable @close="emit('clearFocus')">{{ focusedCapability.label }}</el-tag>
      <el-button v-if="changedDiffRows.length" :disabled="busy" @click="emit('update:showDiffPanel', !showDiffPanel)">
        {{ t('businessObject.boundary.draftDiff') }} ({{ changedDiffRows.length }})
      </el-button>
      <el-button v-operation="'BusinessObject.configuration'" :disabled="busy" @click="emit('reload')">
        {{ t('businessObject.reload') }}
      </el-button>
      <el-button :disabled="busy" @click="emit('addBinding')">{{ t('businessObject.addBinding') }}</el-button>
    </div>

    <el-card v-if="showDiffPanel && changedDiffRows.length" shadow="never" class="detail-section catalog-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">{{ t('businessObject.boundary.draftDiff') }}</h2>
          <el-button text @click="emit('update:showDiffPanel', false)">{{ t('businessObject.studio.back') }}</el-button>
        </div>
      </template>
      <VxeTable :data="changedDiffRows" :min-height="0" border="inner" size="small">
        <VxeColumn :title="t('businessObject.boundary.diffChange')" width="100">
          <template #default="{ row }">
            <el-tag class="app-status-tag" :type="row.status === 'added' ? 'success' : row.status === 'removed' ? 'danger' : 'warning'">
              {{ t('businessObject.boundary.diffStatus.' + row.status) }}
            </el-tag>
          </template>
        </VxeColumn>
        <VxeColumn field="name" :title="t('businessObject.bindingName')" min-width="130" />
        <VxeColumn field="publishedSummary" :title="t('businessObject.boundary.publishedSnapshot')" min-width="200" />
        <VxeColumn field="draftSummary" :title="t('businessObject.boundary.draftSnapshot')" min-width="200" />
      </VxeTable>
    </el-card>

    <p v-if="focusedCapability ? !bindings.some(b => focusedCapability?.bindingIds.has(b.id)) : !bindings.length" class="object-empty-note">
      {{ t('businessObject.noBusinessBindings') }}
    </p>
    <p v-if="bindings.some(b => b.operationCode && b.service === 'WORKFLOW' && !(workflows[b.operationCode]?.length))" class="object-empty-note">
      {{ t('businessObject.noWorkflow') }}
    </p>

    <el-form
      v-for="(b, index) in bindings"
      v-show="!focusedCapability || focusedCapability.bindingIds.has(b.id)"
      :key="b.id"
      :ref="form => bindForm(b.id, form)"
      :model="b"
      :rules="bindingRules"
      label-position="top"
      class="business-border-label-form detail-field-grid business-object-binding"
      :disabled="busy"
    >
      <el-form-item :label="t('businessObject.bindingName')" prop="name">
        <el-input v-model="b.name" maxlength="100" />
      </el-form-item>
      <el-form-item v-if="bindable.length !== 1 || !hasPageOperation(b, descriptor)" :label="t('businessObject.action')" prop="operationId">
        <el-select
          :model-value="b.operationId"
          :placeholder="t('businessObject.selectPageOperation')"
          filterable
          @update:model-value="selectPageOperation(b, descriptor, $event)"
        >
          <el-option
            v-for="a in pageOperations(descriptor)"
            :key="a.operationId"
            :value="a.operationId"
            :label="localizedText(locale, a.nameZh, a.nameEn)"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="!onlyWorkflow" :label="t('businessObject.service')">
        <template #label>
          {{ t('businessObject.service') }}
          <InfoHint v-if="b.service !== 'WORKFLOW' && b.service !== 'PRINT'" :content="t('businessObject.directHint')" />
        </template>
        <el-select v-model="b.service" @change="changeService(b)">
          <el-option
            v-for="mode in descriptor.operations.find(a => a.operationCode === b.operationCode)?.interaction.capabilities.map(c => c.service) || []"
            :key="mode"
            :value="mode"
            :label="t('businessObject.services.' + mode)"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="b.service === 'WORKFLOW'" :label="t('businessObject.workflow')" prop="definitionId">
        <el-select
          :model-value="b.definitionId ? `${b.definitionId}:${b.definitionVersion}` : undefined"
          @visible-change="visible => { if (visible) emit('refreshWorkflows', b.operationCode); }"
          @update:model-value="workflowSelect(b, $event)"
        >
          <el-option
            v-for="w in workflows[b.operationCode] || []"
            :key="`${w.id}:${w.version}`"
            :value="`${w.id}:${w.version}`"
            :label="workflowLabel(w)"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-else-if="b.service === 'PRINT'" :label="t('businessObject.printScene')" required>
        <el-select v-model="b.sceneCode">
          <el-option
            v-for="item in printScenes[b.operationCode] || []"
            :key="item.code"
            :value="item.code"
            :label="item.name + ' · ' + item.code"
          />
        </el-select>
      </el-form-item>
      <el-collapse v-if="hasPageOperation(b, descriptor)" class="binding-entry">
        <el-collapse-item name="entry" :title="guide('technical')">
          <dl class="binding-operation-info">
            <div><dt>{{ t('businessObject.action') }}</dt><dd>{{ descriptor.objectType }}.{{ b.operationCode }}</dd></div>
            <div><dt>{{ t('businessObject.permission') }}</dt><dd>{{ operationAction(descriptor, b.operationId)?.permissionCode }}</dd></div>
            <div v-if="b.definitionId"><dt>{{ t('businessObject.workflow') }}</dt><dd>{{ b.definitionId }} · v{{ b.definitionVersion }}</dd></div>
            <div><dt>{{ t('businessObject.businessEndpoint') }}</dt><dd>{{ operationAction(descriptor, b.operationId)?.pageOperation?.method }} {{ operationAction(descriptor, b.operationId)?.pageOperation?.apiPath }}</dd></div>
          </dl>
        </el-collapse-item>
      </el-collapse>
      <div v-for="(c, ci) in b.conditions" :key="ci" class="business-object-condition">
        <el-select v-model="c.field" :aria-label="t('businessObject.field')" @change="c.operator = 'EQ'">
          <el-option v-for="f in descriptor.fields" :key="f.key" :value="f.key" :label="localizedText(locale, f.nameZh, f.nameEn)" />
        </el-select>
        <el-select v-model="c.operator" :aria-label="t('businessObject.operator')">
          <el-option v-for="op in operators(c.field)" :key="op" :value="op" :label="t('businessObject.operators.' + op)" />
        </el-select>
        <el-input v-model="c.value" :aria-label="t('businessObject.value')" maxlength="200" />
        <el-button @click="b.conditions.splice(ci, 1)">{{ t('businessObject.remove') }}</el-button>
      </div>
      <div class="binding-actions">
        <el-button
          v-if="b.service === 'WORKFLOW' && b.operationCode"
          :disabled="busy"
          v-operation="'WorkflowDefinition.save'"
          @click="emit('createWorkflow', b.operationCode)"
        >
          {{ t('businessObject.createWorkflow') }}
        </el-button>
        <el-button @click="b.conditions.push({ field: '', operator: 'EQ', value: '' })">{{ t('businessObject.addCondition') }}</el-button>
        <el-button type="danger" plain @click="bindings.splice(index, 1)">{{ t('businessObject.removeBinding') }}</el-button>
      </div>
    </el-form>
  </div>
</template>
<style scoped>
.tab-section-stack{display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.object-empty-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.object-config-toolbar{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:8px}
.object-config-toolbar > .el-tag:first-child{margin-inline-end:auto}
.object-config-toolbar .el-button{margin:0}
.business-object-binding{padding:var(--app-content-padding);border:1px solid var(--el-border-color-lighter);border-radius:var(--app-card-radius);background:var(--el-bg-color);align-items:start}
.binding-entry,.binding-operation-info,.business-object-binding>.business-object-condition,.binding-actions{grid-column:1/-1}
.binding-operation-info{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px;margin:0;padding:var(--app-content-padding);background:var(--el-fill-color-light);border-radius:var(--el-border-radius-base)}
.binding-operation-info dt{color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.binding-operation-info dd{margin:4px 0 0;color:var(--el-text-color-primary);overflow-wrap:anywhere}
.binding-actions{display:flex;align-items:center;justify-content:flex-end;gap:8px;flex-wrap:wrap;padding-block-start:var(--app-content-padding);border-top:1px solid var(--el-border-color-lighter)}
.binding-actions .el-button{margin:0}
.business-object-condition{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.business-object-condition>*{flex:1;min-width:100px}
@container(max-width:700px){.binding-operation-info{grid-template-columns:minmax(0,1fr);gap:8px}}
@media(max-width:760px){.object-config-toolbar>.el-button,.binding-actions>.el-button{min-height:44px}}
</style>
