<script setup lang="ts">
import SearchPanel from "./SearchPanel.vue";
import { AppIcon } from "@appnexus/icons";
/**
 * 业务工作区将导航、查询和数据管理收束到同一业务表面，强化当前对象的归属关系。
 * 组件只负责视觉层级和语义区域；Tab 状态、查询条件、权限与数据请求均由业务页面管理。
 */
defineProps<{
  /** 查询区标题；缺省由公共组件提供查询条件文案。 */
  searchTitle?: string;
  /** 搜索插槽是否以单行工具区呈现；默认仍使用可折叠查询面板。 */
  compactSearch?: boolean;
  /** 上层已提供页面标题时省略工作区横幅；默认显示。 */
  hideBanner?: boolean;
  /** 当前工作区业务名称，例如“租户管理”；用于区域无障碍名称。 */
  title: string;
  /** 当前业务视图说明，可随 Tab 同步变化；为空时不占据空间。 */
  description?: string;
  /** 嵌入已有业务页面时隐藏重复页头和外框，按内容自然增高；默认 false，查询及数据区域沿用全局密度。 */
  embedded?: boolean;
}>();
defineSlots<{
  navigation?: () => unknown;
  context?: () => unknown;
  feedback?: () => unknown;
  search?: () => unknown;
  data: () => unknown;
}>();
</script>

<template>
  <section class="business-workspace" :class="{ 'is-embedded': embedded }" :aria-label="title" :aria-description="description">
    <div v-if="!embedded && !hideBanner" class="workspace-banner" data-page-banner><span class="workspace-banner-icon" aria-hidden="true"><AppIcon name="layers" :size="26" /></span><div><h1>{{title}}</h1><p v-if="description">{{description}}</p></div></div>
    <header v-if="$slots.navigation || $slots.context" class="business-workspace__navigation">
      <div v-if="$slots.context" class="business-workspace__context">
        <slot name="context" />
      </div>
      <slot name="navigation" />
    </header>
    <div v-if="$slots.feedback" class="business-workspace__feedback"><slot name="feedback" /></div>
    <section v-if="$slots.search" class="business-workspace__search" :aria-label="compactSearch ? searchTitle : undefined">
      <slot v-if="compactSearch" name="search" />
      <SearchPanel v-else :title="searchTitle" :scope="title"><slot name="search" /></SearchPanel>
    </section>
    <section class="business-workspace__data"><slot name="data" /></section>
  </section>
</template>
