<script setup lang="ts">
import { computed } from "vue";
import { renderApprovalSummary } from "./approvalSummaryMarkdown";

/** 仅渲染审批摘要的 Markdown。关闭外部资源、链接和原始 HTML。 */
const props = defineProps<{ description: string; markdown?: boolean }>();
const content = computed(() => props.markdown ? renderApprovalSummary(props.description) : "");
</script>

<template>
  <div v-if="markdown" class="approval-summary-markdown" v-html="content" />
  <p v-else class="approval-summary-plain">{{ description }}</p>
</template>

<style scoped>
/* 动态审批摘要渲染样式：全部采用 Element Plus 语义变量以适配浅色、深色与系统主题。 */
.approval-summary-markdown {
  min-width: 0;
  overflow-x: auto;
  overflow-wrap: anywhere;
  color: var(--el-text-color-regular);
  font-size: var(--el-font-size-base);
  line-height: 1.65;
}
.approval-summary-markdown :deep(> :first-child) {
  margin-top: 0;
}
.approval-summary-markdown :deep(> :last-child) {
  margin-bottom: 0;
}
.approval-summary-markdown :deep(h1),
.approval-summary-markdown :deep(h2),
.approval-summary-markdown :deep(h3),
.approval-summary-markdown :deep(h4),
.approval-summary-markdown :deep(h5),
.approval-summary-markdown :deep(h6) {
  margin: 16px 0 8px;
  color: var(--el-text-color-primary);
  font-weight: 600;
  line-height: 1.4;
}
.approval-summary-markdown :deep(h1) {
  font-size: 18px;
}
.approval-summary-markdown :deep(h2) {
  font-size: 16px;
}
.approval-summary-markdown :deep(h3) {
  font-size: 15px;
}
.approval-summary-markdown :deep(h4),
.approval-summary-markdown :deep(h5),
.approval-summary-markdown :deep(h6) {
  font-size: 14px;
}
.approval-summary-markdown :deep(p) {
  margin: 0 0 10px;
}
.approval-summary-markdown :deep(ul),
.approval-summary-markdown :deep(ol) {
  margin: 0 0 10px;
  padding-inline-start: 20px;
}
.approval-summary-markdown :deep(li + li) {
  margin-top: 4px;
}
.approval-summary-markdown :deep(blockquote) {
  margin: 0 0 12px;
  padding: 8px 12px;
  border-inline-start: 3px solid var(--el-border-color);
  border-radius: 0 var(--el-border-radius-small) var(--el-border-radius-small) 0;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-secondary);
}
.approval-summary-markdown :deep(blockquote > :first-child) {
  margin-top: 0;
}
.approval-summary-markdown :deep(blockquote > :last-child) {
  margin-bottom: 0;
}
.approval-summary-markdown :deep(hr) {
  border: 0;
  border-top: 1px solid var(--el-border-color-lighter);
  margin: 12px 0;
}
.approval-summary-markdown :deep(table) {
  width: 100%;
  margin: 8px 0 14px;
  border-collapse: collapse;
  background: var(--el-bg-color);
  font-size: var(--el-font-size-small, 13px);
  line-height: 1.5;
}
.approval-summary-markdown :deep(th),
.approval-summary-markdown :deep(td) {
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-lighter);
  text-align: left;
  vertical-align: middle;
}
.approval-summary-markdown :deep(th) {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  font-weight: 600;
  white-space: nowrap;
}
.approval-summary-markdown :deep(td) {
  color: var(--el-text-color-regular);
}
.approval-summary-markdown :deep(tbody tr:hover td) {
  background: var(--el-fill-color-lighter);
}
.approval-summary-markdown :deep(code) {
  padding: 1px 5px;
  border-radius: var(--el-border-radius-small);
  background: var(--el-fill-color-light);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 0.92em;
}
.approval-summary-markdown :deep(pre) {
  margin: 0 0 12px;
  padding: 10px 12px;
  overflow-x: auto;
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-light);
}
.approval-summary-markdown :deep(pre code) {
  padding: 0;
  background: transparent;
}
.approval-summary-plain {
  margin: 0;
  color: var(--el-text-color-regular);
  font-size: var(--el-font-size-base);
  line-height: 1.65;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
