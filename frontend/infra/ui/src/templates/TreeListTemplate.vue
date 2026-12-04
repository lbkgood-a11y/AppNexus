<script setup lang="ts">
import SearchPanel from "../SearchPanel.vue";
import { computed, useId } from "vue";
import { useI18n } from "vue-i18n";
import { AppIcon } from "@appnexus/icons";

/**
 * T02 左树右列表模板：以单一内容表面组织范围树、查询区和列表区。
 * 树与数据请求仍由业务页负责；模板只管理分栏、折叠和响应式，不把树选择当作权限边界。
 */
const props = withDefaults(defineProps<{
  /** 查询区标题；缺省由公共组件提供查询条件文案。 */
  searchTitle?: string;
  /** 独立页面顶部标题；以模板标签栏呈现，嵌入已有导航工作区时可省略。 */
  title?: string;
  /** 树的业务名称，使用已翻译文案；收起后作为窄栏标识，缺省时仅保留展开按钮。 */
  treeLabel?: string;
  /** 是否收起左侧树；受控状态由业务页持有。 */
  collapsed?: boolean;
  /** 左树宽度，单位 px；默认必须省略以继承全局220px。仅已记录业务理由的例外可指定220–360px，不能为视觉偏好覆写。 */
  treeWidth?: number;
  /** 嵌入 BusinessWorkspace 时移除重复外框，默认 false。 */
  embedded?: boolean;
  /** 树与列表共用读取接口时，列表首次成功后再挂载树。独立树缺省可立即加载。 */
  treeReady?: boolean;
}>(), { collapsed: false, embedded: false, treeReady: true });
const emit = defineEmits<{ "update:collapsed": [value: boolean] }>();
defineSlots<{ navigation?: () => unknown; treeHeader?: () => unknown; tree: () => unknown; header?: () => unknown; search?: () => unknown; toolbar?: () => unknown; table: () => unknown; pagination?: () => unknown; feedback?: () => unknown }>();
const { t } = useI18n();
const treePanelId = useId();
const treeToggleLabel = computed(() => t(props.collapsed ? "management.expandTree" : "management.collapseTree"));
const style = computed(() => ({ "--tree-panel-width": props.treeWidth === undefined ? "var(--app-category-width, 220px)" : `${Math.min(360, Math.max(220, props.treeWidth))}px` }));
</script>

<template>
  <div class="tree-list-template" :class="{ 'is-tree-collapsed': collapsed, 'is-embedded': embedded }" :style="style">
    <component :is="embedded ? 'section' : 'el-card'" class="tree-list-template__surface" shadow="never">
      <header v-if="title || $slots.navigation" class="tree-list-template__navigation">
        <slot name="navigation">
          <div class="workspace-banner" data-page-banner><span class="workspace-banner-icon" aria-hidden="true"><AppIcon name="layers" :size="26" /></span><h1>{{title}}</h1></div>
        </slot>
      </header>
      <div class="tree-list-template__layout">
        <aside class="tree-list-template__aside">
          <header class="tree-list-template__tree-header">
            <div v-show="!collapsed" class="tree-list-template__tree-heading"><slot name="treeHeader" /></div>
            <!-- 在按钮上保留树的展开状态，避免提示浮层接管 aria-expanded。 -->
            <el-button text class="tree-list-template__toggle" :title="treeToggleLabel"
              :aria-label="treeToggleLabel" :aria-expanded="String(!collapsed)" :aria-controls="treePanelId"
              @click="emit('update:collapsed', !collapsed)">
              <AppIcon :name="collapsed ? 'expandPanel' : 'collapsePanel'" :size="18" />
            </el-button>
          </header>
          <el-button v-if="collapsed && treeLabel" text class="tree-list-template__identity" :aria-label="`${t('management.expandTree')}：${treeLabel}`" @click="emit('update:collapsed', false)">
            <AppIcon name="organization" :size="18" />
            <span>{{ treeLabel }}</span>
          </el-button>
          <div v-show="!collapsed" :id="treePanelId" class="tree-list-template__tree"><slot v-if="treeReady" name="tree" /></div>
        </aside>
        <main class="tree-list-template__content">
          <header v-if="$slots.header" class="tree-list-template__header"><slot name="header" /></header>
          <div v-if="$slots.feedback" class="tree-list-template__feedback"><slot name="feedback" /></div>
          <section v-if="$slots.search" class="tree-list-template__search"><SearchPanel :title="searchTitle" :scope="title"><slot name="search" /></SearchPanel></section>
          <section class="tree-list-template__data">
            <div v-if="$slots.toolbar" class="template-toolbar"><slot name="toolbar" /></div>
            <div class="template-table"><slot name="table" /></div>
            <div v-if="$slots.pagination" class="template-pagination"><slot name="pagination" /></div>
          </section>
        </main>
      </div>
    </component>
  </div>
</template>
