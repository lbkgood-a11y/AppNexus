<script setup lang="ts">
import BusinessObjectCatalog from './BusinessObjectCatalog.vue';
import BusinessConfigurationWorkbench from './BusinessConfigurationWorkbench.vue';
import type { BusinessObjectApi } from './index';

/** 兼容入口：按构建模式分派至平台业务对象目录或租户业务配置工作台，避免单文件混层。 */
defineOptions({ inheritAttrs: false });
defineProps<{
  allowed?: (code: string) => boolean;
  api: BusinessObjectApi;
  platform?: boolean;
  errorText: (e: unknown) => string;
}>();
</script>
<template>
  <BusinessObjectCatalog v-if="platform" v-bind="$attrs" :api="api" :error-text="errorText" />
  <BusinessConfigurationWorkbench v-else v-bind="$attrs" :api="api" :allowed="allowed" :error-text="errorText" />
</template>
