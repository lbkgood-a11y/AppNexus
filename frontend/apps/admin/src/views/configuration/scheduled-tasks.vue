<script setup lang="ts">
import ScheduledTaskManagement, { type ScheduledTaskManagementApi } from "@appnexus/configuration/scheduled-tasks";
import { masterDataApi } from "@/api/masterData";
import { scheduledTasksApi } from "@/api/scheduledTasks";
import { requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";

/** 租户定时任务宿主薄壳：注入定时任务 API、主数据仓库查询与当前租户上下文，业务逻辑位于 @appnexus/configuration。 */
const api: ScheduledTaskManagementApi = {
  ...scheduledTasksApi,
  searchWarehouses: async keyword => {
    const { rows } = await masterDataApi.list("warehouse", { keyword, enabled: true, page: 1, size: 20 });
    return rows;
  }
};
</script>

<template>
  <ScheduledTaskManagement
    :api="api"
    :tenant-key="currentTenant ? `${currentTenant.tenantId}:${currentTenant.version}` : ''"
    :error-text="requestErrorMessage"
  />
</template>
