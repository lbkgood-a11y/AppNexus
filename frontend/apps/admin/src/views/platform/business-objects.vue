<script setup lang="ts">
import BusinessObjectCatalog from '@appnexus/business-object/catalog';
import { businessObjectApi } from '@/api/businessObjects';
import { requestErrorMessage } from '@/utils/http';
/** 平台业务对象目录与治理中心，不读取租户草稿或业务原文。 */
const api = businessObjectApi(true);
</script>
<template><BusinessObjectCatalog :api="api" :error-text="requestErrorMessage" /></template>
