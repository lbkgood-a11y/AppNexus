<script setup lang="ts">
import { computed } from "vue";
import { renderApprovalSummary } from "./approvalSummaryMarkdown";

/** 仅渲染审批摘要的 Markdown。关闭外部资源、链接和原始 HTML。 */
const props = defineProps<{ description: string; markdown?: boolean }>();
const content = computed(() => props.markdown ? renderApprovalSummary(props.description) : "");
</script>

<template>
  <div v-if="markdown" class="approval-summary-markdown" v-html="content" />
  <p v-else>{{ description }}</p>
</template>

<style scoped>
.approval-summary-markdown {
  min-width: 0;
  overflow-x: auto;
  overflow-wrap: anywhere;
  color: var(--el-text-color-primary);
}
.approval-summary-markdown :deep(table) {
  border-collapse: collapse;
}
.approval-summary-markdown :deep(th),
.approval-summary-markdown :deep(td) {
  padding: var(--app-section-gap, 8px);
  border: var(--el-border);
}
.approval-summary-markdown :deep(th) {
  background: var(--el-fill-color-light);
}
.approval-summary-markdown :deep(pre) {
  overflow-x: auto;
}
</style>
