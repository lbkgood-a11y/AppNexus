<script setup lang="ts">
import ProjectWorkspace from "@appnexus/supply-chain/projects";
import { tradeProjects } from "@/api/tradeProjects";
import { workflowApi } from "@/api/workflow";
import { requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";
import { projectOptions } from "./projectOptions";

defineOptions({ inheritAttrs: false });
</script>

<template>
  <ProjectWorkspace
    v-bind="$attrs"
    :api="tradeProjects"
    :options-api="projectOptions"
    :withdraw="workflowApi.withdraw"
    :tenant-id="currentTenant?.tenantId"
    :error-text="requestErrorMessage"
  />
</template>
