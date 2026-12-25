<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { nodePermissions, type MenuPermissionNode } from "./menuPermissionView";

/**
 * 递归组合 Element Plus 复选框与折叠面板；
 * 支持父级一键全部展开/收起指令，同时保留单分支手动折叠与已选数量徽标展示。
 */
const props = defineProps<{
  node: MenuPermissionNode;
  selected: string[];
  disabled: boolean;
  expandSignal?: { mode: "expand" | "collapse"; version: number };
}>();
const emit = defineEmits<{ toggle: [ids: string[], enabled: boolean] }>();
const { locale, t } = useI18n();
const expanded = ref<string[]>([props.node.id]);

watch(
  () => props.expandSignal?.version,
  () => {
    if (!props.expandSignal) return;
    expanded.value = props.expandSignal.mode === "expand" ? [props.node.id] : [];
  }
);

const items = computed(() => nodePermissions(props.node));
const selectedCount = computed(() => items.value.filter(item => props.selected.includes(item.id)).length);
const checked = computed(() => items.value.length > 0 && selectedCount.value === items.value.length);
const partial = computed(() => selectedCount.value > 0 && selectedCount.value < items.value.length);
</script>

<template>
  <el-collapse v-model="expanded" class="menu-permission-branch">
    <el-collapse-item :name="node.id">
      <template #title>
        <div class="branch-heading">
          <div class="branch-title-group">
            <span>{{ node.label }}</span>
            <el-tag
              v-if="items.length"
              size="small"
              :type="checked ? 'success' : partial ? 'warning' : 'info'"
              effect="plain"
            >
              {{ selectedCount }} / {{ items.length }}
            </el-tag>
          </div>
          <el-checkbox
            :model-value="checked"
            :indeterminate="partial"
            :disabled="disabled || !items.length"
            :aria-label="node.label + ' · ' + t('authorizationCenter.selectResource')"
            @click.stop
            @change="value => emit('toggle', items.map(item => item.id), Boolean(value))"
          >
            {{ t("authorizationCenter.selectResource") }}
          </el-checkbox>
        </div>
      </template>
      <div v-if="node.items.length" class="menu-operation-grid">
        <el-checkbox
          v-for="item in node.items"
          :key="item.id"
          :model-value="selected.includes(item.id)"
          :disabled="disabled || !item.enabled"
          @change="value => emit('toggle', [item.id], Boolean(value))"
        >
          <span>{{ locale.startsWith("zh") ? item.nameZh : item.nameEn }}</span>
          <small>{{ item.code }}</small>
        </el-checkbox>
      </div>
      <MenuPermissionBranch
        v-for="child in node.children"
        :key="child.id"
        :node="child"
        :selected="selected"
        :disabled="disabled"
        :expand-signal="expandSignal"
        @toggle="(ids, enabled) => emit('toggle', ids, enabled)"
      />
    </el-collapse-item>
  </el-collapse>
</template>

<style scoped>
.menu-permission-branch { border-top: 0; margin: 0 0 4px; border: 1px solid var(--el-border-color-lighter); border-radius: var(--el-border-radius-base); padding: 0 8px; }
/* 收紧分组边缘留白；移动端仍保留 44px 标题和勾选命中高度。 */
.menu-permission-branch :deep(.el-collapse-item__header) { min-height: 34px; height: auto; padding: 0; }
.menu-permission-branch :deep(.el-collapse-item__content) { padding-bottom: 4px; }
.branch-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; width: 100%; padding-right: 12px; text-align: left; font-weight: 600; }
.branch-title-group { display: flex; align-items: center; gap: 8px; min-width: 0; }
/* 功能权限桌面端四列；窄屏两列、手机单列，长权限编码允许换行。 */
.menu-operation-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 16px; padding: 4px 0; }
.menu-operation-grid :deep(.el-checkbox) { height: auto; min-height: 40px; margin: 0; align-items: flex-start; }
.menu-operation-grid :deep(.el-checkbox__input) { margin-top: 4px; }
.menu-operation-grid :deep(.el-checkbox__label) { display: flex; flex-direction: column; gap: 2px; white-space: normal; overflow-wrap: anywhere; }
small { color: var(--el-text-color-secondary); }
@media (min-width: 701px) and (max-width: 1100px) {
  .menu-operation-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 700px) {
  .menu-operation-grid { grid-template-columns: 1fr; }
  .menu-operation-grid :deep(.el-checkbox) { min-height: 44px; }
  .menu-permission-branch :deep(.el-collapse-item__header) { min-height: 44px; height: auto; padding: 0; }
  .menu-permission-branch :deep(.el-collapse-item__content) { padding-bottom: 4px; }
  .branch-heading { flex-wrap: wrap; gap: 4px; }
  .menu-permission-branch { padding: 0 8px; }
}
</style>
