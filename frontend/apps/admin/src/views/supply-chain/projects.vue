<script setup lang="ts">
import ProjectWorkspace from "@appnexus/supply-chain/projects";
import { issueObjectCode, listCodingOptions } from "@/api/objectExecution";
import { tradeProjects } from "@/api/tradeProjects";
import { workflowApi } from "@/api/workflow";
import { requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";
import { projectOptions } from "./projectOptions";

defineOptions({ inheritAttrs: false });

/** 复用平台对象编码接口，供业务项目新建表单查询规则和发号。 */
const codingApi = {
  listOptions: () => listCodingOptions("TradeProject", "projectNo"),
  issue: (key: string, requestId: string) => issueObjectCode("TradeProject", key, requestId)
};
</script>

<template>
  <ProjectWorkspace
    v-bind="$attrs"
    :api="tradeProjects"
    :options-api="projectOptions"
    :coding-api="codingApi"
    :withdraw="workflowApi.withdraw"
    :tenant-id="currentTenant?.tenantId"
    :error-text="requestErrorMessage"
  />
</template>
