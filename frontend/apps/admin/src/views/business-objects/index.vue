<script setup lang="ts">
import { canPublishOperation } from '@/directives/operation';
import BusinessConfigurationWorkbench from '@appnexus/business-object/workbench';
import { businessObjectApi } from '@/api/businessObjects';
import { requestErrorMessage } from '@/utils/http';
/** 租户业务配置与运行保障工作台，仅管理已开放的可配置业务对象。 */
const api = businessObjectApi();
</script>
<template><BusinessConfigurationWorkbench :api="api" :allowed="canPublishOperation" :error-text="requestErrorMessage" /></template>
