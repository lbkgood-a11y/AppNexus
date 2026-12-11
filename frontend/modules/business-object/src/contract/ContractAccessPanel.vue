<script setup lang="ts">
import { computed } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn, InfoHint } from '@appnexus/ui';
import type { Descriptor } from '../index';

/** 只读权限声明面板；展示资源依据、操作范围、条件字段及字段保护元数据。 */
const props = defineProps<{ descriptor: Descriptor; platform?: boolean }>();
const { t, locale } = useI18n();
const guide = (key: string) => t('businessObject.guide.' + key);

const accessDomains = computed(() =>
  [props.descriptor.dataAccess, props.descriptor.dataAccess?.otherDomain].flatMap(d => (d ? [d] : []))
);

const scopeResources = computed(() => accessDomains.value.flatMap(domain =>
  domain.resources.map(resource => ({
    ...resource,
    scope: domain.scope,
    parent: domain.resources.find(item => item.resource === resource.parentResource),
    ownership: resource.parentResource ? undefined : domain.dimensions?.find(field => field.field === domain.standardCrud?.ownershipField)
  }))
));

const accessOperations = computed(() => accessDomains.value.flatMap(domain =>
  props.descriptor.operations.map(operation => ({
    ...operation,
    scopes: (domain.operationScopes[operation.operationCode] ?? []).flatMap(scope => {
      if (scope === 'ALL') return [scope];
      if (scope !== 'RULES') return [];
      if (operation.permissionCode.endsWith(':create')) return [scope];
      const hasConditions = domain.dimensions?.some(field => !field.operationCodes?.length || field.operationCodes.includes(operation.operationCode));
      return hasConditions ? ['RECORDS', 'RULES'] : ['RECORDS'];
    }),
    guarded: domain.standardCrud?.operations.includes(operation.operationCode) ?? false,
    scope: domain.scope
  })).filter(operation => operation.scopes.length)
));

const conditionFields = computed(() => accessDomains.value.flatMap(domain => (domain.dimensions ?? []).map(field => ({
  ...field,
  applicableOperations: props.descriptor.operations.filter(operation =>
    (domain.operationScopes[operation.operationCode] ?? []).includes('RULES') &&
    (!field.operationCodes?.length || field.operationCodes.includes(operation.operationCode)))
}))));

const protectedFields = computed(() => accessDomains.value.flatMap(domain => domain.resources.flatMap(resource =>
  resource.fields.map(field => ({ ...field, resourceNameZh: resource.nameZh, resourceNameEn: resource.nameEn }))
)));
</script>
<template>
  <div class="object-contract-sections">
    <el-card shadow="never" class="detail-section catalog-panel access-panel">
      <template #header>
        <div class="detail-section-heading"><h2 class="detail-section-title">{{t('businessObject.accessBasis')}}</h2></div>
      </template>
      <VxeTable v-if="scopeResources.length" size="small" :min-height="0" :data="scopeResources" :column-config="{resizable:true}" border="inner">
        <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('authorizationCenter.fieldResource')" min-width="140"/>
        <VxeColumn field="resource" :title="platform ? guide('resourceCode') : t('businessObject.code')" min-width="190">
          <template #default="{row}"><code>{{row.resource}}</code></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.accessOwnership')" min-width="135"><template #default="{row}">{{row.ownership?(locale.startsWith('zh')?row.ownership.nameZh:row.ownership.nameEn):'—'}}</template></VxeColumn>
        <VxeColumn :title="t('businessObject.accessParent')" min-width="135"><template #default="{row}">{{row.parent?(locale.startsWith('zh')?row.parent.nameZh:row.parent.nameEn):'—'}}</template></VxeColumn>
      </VxeTable>
      <p v-else class="object-empty-note">{{t('businessObject.noAccessDeclaration')}}</p>
    </el-card>

    <el-card shadow="never" class="detail-section catalog-panel access-panel">
      <template #header>
        <div class="detail-section-heading"><h2 class="detail-section-title">{{t('businessObject.accessOperationScopes')}}<InfoHint :content="t('businessObject.accessConnectionHint')"/></h2></div>
      </template>
      <VxeTable v-if="accessOperations.length" size="small" :min-height="0" :data="accessOperations" :column-config="{resizable:true}" border="inner">
        <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.action')" min-width="145"/>
        <VxeColumn field="permissionCode" :title="t('businessObject.permission')" min-width="218">
          <template #default="{row}"><code>{{row.permissionCode || '—'}}</code></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.accessOperationScopes')" min-width="132"><template #default="{row}">{{row.scopes.map((scope: string)=>t('authorizationCenter.scopes.'+scope)).join('、')}}</template></VxeColumn>
        <VxeColumn :title="t('businessObject.accessConnection')" min-width="134"><template #default="{row}"><el-tag class="app-status-tag" :type="row.guarded?'success':platform?'primary':'info'">{{t(row.guarded?'businessObject.accessGuarded':'businessObject.accessDeclared')}}</el-tag></template></VxeColumn>
      </VxeTable>
      <p v-else class="object-empty-note">{{t('businessObject.noAccessOperations')}}</p>
      <header v-if="conditionFields.length"><h2 class="detail-section-title">{{t('businessObject.accessConditionFields')}}</h2></header>
      <VxeTable v-if="conditionFields.length" size="small" :min-height="0" :data="conditionFields" :column-config="{resizable:true}" border="inner">
        <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.name')" min-width="140" />
        <VxeColumn field="field" :title="t('businessObject.accessFieldKey')" min-width="150" />
        <VxeColumn :title="t('businessObject.action')" min-width="160"><template #default="{row}">{{row.applicableOperations.map((operation: Descriptor['operations'][number])=>locale.startsWith('zh')?operation.nameZh:operation.nameEn).join('、')||'—'}}</template></VxeColumn>
        <VxeColumn :title="t('businessObject.conditionOperators')" min-width="150"><template #default="{row}">{{row.operators.map((operator: string)=>t('authorizationCenter.rules.operators.'+operator)).join('、')}}</template></VxeColumn>
        <VxeColumn :title="t('authorizationCenter.rules.parameter')" min-width="160"><template #default="{row}">{{row.parameters?.map((parameter: string)=>t('authorizationCenter.rules.parameters.'+parameter)).join('、')||'—'}}</template></VxeColumn>
        <VxeColumn :title="t('businessObject.conditionSource')" min-width="200"><template #default="{row}">{{t('businessObject.conditionSources.'+(row.source||'TEXT'))}}{{row.dictionary?' · '+row.dictionary:''}}</template></VxeColumn>
      </VxeTable>
      <p v-else class="object-empty-note">{{guide('noScopeFields')}}</p>
    </el-card>

    <el-card shadow="never" class="detail-section catalog-panel access-panel">
      <template #header>
        <div class="detail-section-heading"><h2 class="detail-section-title">{{t('businessObject.accessProtectedFields')}}</h2></div>
      </template>
      <VxeTable v-if="protectedFields.length" size="small" :min-height="0" :data="protectedFields" :column-config="{resizable:true}" border="inner">
        <VxeColumn v-if="!platform || scopeResources.length > 1" :field="locale.startsWith('zh')?'resourceNameZh':'resourceNameEn'" :title="t('authorizationCenter.fieldResource')" min-width="160" />
        <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.name')" min-width="150" />
        <VxeColumn field="field" :title="t('businessObject.accessFieldKey')" min-width="180">
          <template #default="{row}"><code>{{row.field}}</code></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.protectionModes')" min-width="240">
          <template #default="{row}">
            <div class="protection-modes">
              <el-tag v-for="mode in row.modes" :key="mode" type="info" size="small">{{t('authorizationCenter.fieldModes.'+mode)}}</el-tag>
              <span v-if="!row.modes.length">—</span>
            </div>
          </template>
        </VxeColumn>
      </VxeTable>
      <p v-else class="object-empty-note">{{t('businessObject.noProtectedFields')}}</p>
    </el-card>
  </div>
</template>
<style scoped>
.object-contract-sections{container-type:inline-size;display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.access-panel{min-width:0}
.access-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.access-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.access-panel .object-empty-note{margin:0;padding-block:var(--app-content-padding);color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.protection-modes{display:flex;align-items:center;flex-wrap:wrap;gap:4px}
.access-panel .app-status-tag,.protection-modes .el-tag{white-space:normal;height:auto;min-height:20px}
</style>
