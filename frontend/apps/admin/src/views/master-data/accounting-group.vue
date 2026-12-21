<script setup lang="ts">
import AccountingGroupManagement from "@appnexus/master-data/accounting-group-management";
import { accountingGroupApi } from "@/api/masterData";
import { requestErrorMessage } from "@/utils/http";

/** 核算组管理应用装配；复用模板工作区并接入真实后端接口。 */
</script>
<template>
  <AccountingGroupManagement :api="accountingGroupApi" :error-text="requestErrorMessage" />
</template>
