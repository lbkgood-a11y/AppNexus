<script setup lang="ts">
import ErrorMessageManagement from "@appnexus/configuration/error-messages";
import {
  listErrorMessages,
  previewErrorMessage,
  publishErrorMessage,
  readErrorMessage,
  rollbackErrorMessage,
  saveErrorMessage
} from "@/api/errorMessages";
import { requestErrorMessage } from "@/utils/http";

/** 平台错误文案管理宿主薄壳：注入第一方 API 契约，业务逻辑位于 @appnexus/configuration。 */
const api = {
  list: listErrorMessages,
  read: readErrorMessage,
  save: saveErrorMessage,
  preview: previewErrorMessage,
  publish: publishErrorMessage,
  rollback: rollbackErrorMessage
};
</script>

<template>
  <ErrorMessageManagement :api="api" :error-text="requestErrorMessage" />
</template>
