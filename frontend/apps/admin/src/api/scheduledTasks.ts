import { currentTenant } from "@/utils/tenantContext";
import { http } from "@/utils/http";

/** UTC 分钟锚点及固定间隔。间隔为 0 时只自动执行一次。 */
export interface TaskDefinition {
  name: string;
  startsAt: string;
  intervalMinutes: number;
}

/** 服务端计划，编辑和启停需携带最后读取的修订号。 */
export interface ScheduledPlan {
  id: string;
  definition: TaskDefinition;
  enabled: boolean;
  revision: number;
  nextTriggerAt: string | null;
  createdBy: string | null;
  createdAt: string;
  updatedBy: string | null;
  updatedAt: string;
}

/** 持久化执行摘要，自动执行没有发起账号。 */
export interface ScheduledRun {
  id: string;
  triggerSource: "MANUAL" | "SCHEDULE";
  status: "SUCCEEDED" | "SKIPPED";
  scheduledAt: string | null;
  startedAt: string | null;
  finishedAt: string;
  failureCode: string | null;
}

const path = "/api/configuration/scheduled-tasks";

/** 所有写入沿用会话 CSRF 与可信租户头，在取 CSRF 期间切换租户则丢弃。 */
async function write<T>(method: "post" | "put", suffix: string, data: object): Promise<T> {
  const tenant = currentTenant.value;
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  if (!tenant || currentTenant.value !== tenant) throw new Error("Tenant context changed");
  return http.request<T>(method, path + suffix, {
    data,
    headers: { [csrf.headerName]: csrf.token }
  });
}

/** 当前租户的任务计划与执行记录。分页大小由服务端固定为 50。 */
export const scheduledTasksApi = {
  list: (offset: number) => http.request<ScheduledPlan[]>("get", path, { params: { offset } }),
  create: (definition: TaskDefinition) => write<ScheduledPlan>("post", "", definition),
  update: (id: string, revision: number, definition: TaskDefinition) =>
    write<ScheduledPlan>("put", "/" + id, { revision, definition }),
  enable: (id: string, revision: number, enabled: boolean) =>
    write<ScheduledPlan>("put", "/" + id + "/enabled", { revision, enabled }),
  preview: (definition: TaskDefinition) => write<string[]>("post", "/preview", definition),
  run: (id: string, requestKey: string) => write<ScheduledRun>("post", "/" + id + "/runs", { requestKey }),
  runs: (id: string, offset: number) =>
    http.request<ScheduledRun[]>("get", path + "/" + id + "/runs", { params: { offset } })
};
