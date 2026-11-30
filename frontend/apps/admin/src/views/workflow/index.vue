<script setup lang="ts">
import WorkflowCenter from "@appnexus/workflow/center";
import { AppIcon } from "@appnexus/icons";
import { useI18n } from "vue-i18n";
import { useRouter } from "vue-router";
import { workflowApi } from "@/api/workflow";
import { requestErrorMessage } from "@/utils/http";

const router = useRouter();
const { t } = useI18n();
</script>
<template>
  <WorkflowCenter :api="workflowApi" :error-text="requestErrorMessage">
    <template #launch-shortcuts>
      <el-button v-if="router.hasRoute('WarehousingInboundNotices')" v-operation="'BulkWarehouseStockBalance.list_inbound_notices'"
        type="primary" plain @click="router.push({ name: 'WarehousingInboundNotices' })">
        <AppIcon name="document" :size="18" />
        {{ t("workflow.inboundNoticeShortcut") }}
      </el-button>
    </template>
  </WorkflowCenter>
</template>
