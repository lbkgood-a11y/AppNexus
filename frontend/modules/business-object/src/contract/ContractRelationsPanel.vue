<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { VxeTable, VxeColumn, localizedText } from '@appnexus/ui';
import { AppIcon } from '@appnexus/icons';
import type { CatalogRow, Descriptor, ObjectRelation } from '../index';

/** 只读对象关系与主从资源层级面板；名称只从当前可见目录回填。 */
const props = defineProps<{ descriptor: Descriptor; relations: ObjectRelation[]; catalogRows: CatalogRow[] }>();
const { t, locale } = useI18n();
const relationText = (key: string) => t('businessObject.relation.' + key);
const name = (d: Descriptor) => localizedText(locale.value, d.nameZh, d.nameEn);

const relationQuery = ref('');
const resourceQuery = ref('');
watch(() => props.descriptor.objectType, () => { relationQuery.value = ''; resourceQuery.value = ''; });

const relationRows = computed(() => {
  const names = new Map(props.catalogRows.map(({ descriptor }) => [descriptor.objectType, name(descriptor)]));
  const query = relationQuery.value.trim().toLowerCase();
  return props.relations.map(edge => ({
    ...edge,
    sourceName: names.get(edge.source),
    targetName: names.get(edge.target)
  })).filter(edge => {
    const def = edge.definition;
    return !query || [edge.source, edge.sourceName, edge.target, edge.targetName,
      edge.authorizedOperation, edge.writeOwner, def.keySource, def.kind, relationText(def.kind),
      relationText(def.cardinality), relationText(def.required ? 'required' : 'optional'),
      relationText(def.withdrawal)].some(value => value?.toLowerCase().includes(query));
  });
});

const scopeResources = computed(() =>
  [props.descriptor.dataAccess, props.descriptor.dataAccess?.otherDomain].flatMap(d => (d ? [d] : []))
    .flatMap(domain => domain.resources.map(resource => ({
      ...resource,
      scope: domain.scope,
      parent: domain.resources.find(item => item.resource === resource.parentResource)
    })))
);

const resourceRows = computed(() => {
  const query = resourceQuery.value.trim().toLowerCase();
  return scopeResources.value.filter(row => !query || [
    row.resource, row.nameZh, row.nameEn, row.parentResource, row.parent?.nameZh,
    row.parent?.nameEn, row.scope, row.scope && relationText(row.scope)
  ].some(value => value?.toLowerCase().includes(query)));
});
</script>
<template>
  <div class="object-contract-sections">
    <el-card shadow="never" class="detail-section catalog-panel relation-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">{{relationText('links')}} <el-tag type="info">{{relationRows.length}}</el-tag></h2>
          <el-input v-if="relations.length" v-model="relationQuery" class="entry-search" clearable
            :placeholder="relationText('searchLinks')" :aria-label="relationText('searchLinks')">
            <template #prefix><AppIcon name="search" :size="18"/></template>
          </el-input>
        </div>
      </template>
      <el-empty v-if="!relations.length" :description="relationText('emptyLinks')" :image-size="48"/>
      <VxeTable v-else :data="relationRows" border="inner" :column-config="{resizable:true}" :min-height="0">
        <VxeColumn :title="relationText('edge')" min-width="225">
          <template #default="{row}">
            <div v-for="side in ['source','target']" :key="side" class="relation-end">
              <el-tag size="small" :type="row[side]===descriptor.objectType?'primary':'info'">{{relationText(side)}}</el-tag>
              <div>
                <strong>{{row[side+'Name'] || row[side]}}</strong>
                <el-tag type="info" size="small">v{{row[side+'Version']}}</el-tag>
                <div v-if="row[side+'Name']" class="entry-code">{{row[side]}}</div>
              </div>
            </div>
          </template>
        </VxeColumn>
        <VxeColumn :title="relationText('kind')" min-width="150">
          <template #default="{row}">
            <el-tag size="small">{{relationText(row.definition.kind)}}</el-tag>
            <div>{{relationText(row.definition.cardinality)}} · {{relationText(row.definition.required?'required':'optional')}}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="relationText('operation')" min-width="180">
          <template #default="{row}">
            <code>{{row.authorizedOperation || '—'}}</code>
            <div class="relation-note">{{relationText('owner')}} · {{row.writeOwner || '—'}}</div>
          </template>
        </VxeColumn>
        <VxeColumn :title="relationText('key')" min-width="155">
          <template #default="{row}">
            <code>{{row.definition.keySource || '—'}}</code>
            <div class="relation-note">{{relationText('withdrawal')}} · {{relationText(row.definition.withdrawal)}}</div>
          </template>
        </VxeColumn>
      </VxeTable>
    </el-card>

    <el-card shadow="never" class="detail-section catalog-panel relation-panel">
      <template #header>
        <div class="detail-section-heading catalog-heading">
          <h2 class="detail-section-title">{{relationText('resources')}} <el-tag type="info">{{resourceRows.length}}</el-tag></h2>
          <el-input v-if="scopeResources.length" v-model="resourceQuery" class="entry-search" clearable
            :placeholder="relationText('searchResources')" :aria-label="relationText('searchResources')">
            <template #prefix><AppIcon name="search" :size="18"/></template>
          </el-input>
        </div>
      </template>
      <el-empty v-if="!scopeResources.length" :description="relationText('emptyResources')" :image-size="48"/>
      <VxeTable v-else :data="resourceRows" border="inner" :column-config="{resizable:true}" :min-height="0">
        <VxeColumn :title="t('authorizationCenter.fieldResource')" min-width="135">
          <template #default="{row}"><strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.studio.resource')" min-width="180">
          <template #default="{row}"><code>{{row.resource}}</code></template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.studio.scope')" min-width="120">
          <template #default="{row}">
            <el-tag v-if="row.scope" size="small">{{relationText(row.scope)}}</el-tag>
            <span v-else>—</span>
          </template>
        </VxeColumn>
        <VxeColumn :title="t('businessObject.studio.parentResource')" min-width="165">
          <template #default="{row}">
            <div v-if="row.parent">{{locale.startsWith('zh') ? row.parent.nameZh : row.parent.nameEn}}</div>
            <code>{{row.parentResource || '—'}}</code>
          </template>
        </VxeColumn>
      </VxeTable>
    </el-card>
  </div>
</template>
<style scoped>
.object-contract-sections{container-type:inline-size;display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.relation-panel{min-width:0}
.relation-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}
.relation-panel :deep(.el-empty){padding:var(--app-content-padding)}
.relation-panel code,.relation-note,.relation-end{white-space:normal;overflow-wrap:anywhere}
.relation-panel code{color:var(--el-text-color-regular)}
.relation-end{display:flex;align-items:flex-start;gap:8px}
.relation-end + .relation-end{margin-top:8px}
.relation-end strong + .el-tag{margin-inline-start:6px}
.relation-note{margin-top:4px;color:var(--el-text-color-regular);font-size:var(--el-font-size-small)}
.catalog-heading{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code{margin-top:4px;font-size:var(--el-font-size-small);font-family:monospace;color:var(--el-text-color-regular);overflow-wrap:anywhere;white-space:normal}
</style>
