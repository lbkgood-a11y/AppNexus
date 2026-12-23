<script setup lang="ts">
import ScheduledCatalogManagement from "@appnexus/configuration/scheduled-catalog";
import { scheduledCatalogApi } from "@/api/scheduledCatalog";
import { requestErrorMessage } from "@/utils/http";

/** 平台定时任务目录宿主薄壳：注入第一方 API 与安全错误提取，业务逻辑位于 @appnexus/configuration。 */
</script>

<template>
  <ScheduledCatalogManagement :api="scheduledCatalogApi" :error-text="requestErrorMessage" />
</template>
