import { currentTenant } from "@/utils/tenantContext";
import { http } from "@/utils/http";
import type { RecordAudit } from "@appnexus/ui";

/** UTC 分钟锚点及固定间隔。间隔为 0 时只自动执行一次。 */
export interface TaskDefinition {
  name: string;
  startsAt: string | null;
  intervalMinutes: number;
  catalogId?: string | null;
  warehouseId?: string | null;
  timeZone?: string | null;
  dailyTime?: string | null;
}

/** 服务端计划，编辑和启停需携带最后读取的修订号。 */
export interface ScheduledPlan {
  id: string;
  definition: TaskDefinition;
  enabled: boolean;
  revision: number;
  targetKey: string;
  nextTriggerAt: string | null;
  createdBy: string | null;
  createdAt: string;
  updatedBy: string | null;
  updatedAt: string;
  audit?: RecordAudit;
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
  snapshotId?: string | null;
}

/** 当前租户已获开放且已接通执行器的任务目录项。 */
export interface CatalogOption {
  id: string;
  nameZh: string;
  nameEn: string;
  targetKey: string;
}

/** 已授权的快照详情，数量以十进制文本保留仓储精度。 */
export interface InventorySnapshotDetail {
  id: string;
  warehouseId: string;
  warehouseName: string;
  businessDate: string;
  observedAt: string;
  audit?: RecordAudit;
  hasMore: boolean;
  lines: { productId: string; productName: string; unitId: string; unitName: string; onHand: string; pending: string }[];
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
  snapshot: (id: string, offset: number) => http.request<InventorySnapshotDetail>("get",
    "/api/bulk-warehouse-inventory-snapshots/" + encodeURIComponent(id), { params: { offset } }),
  catalogOptions: () => http.request<CatalogOption[]>("get", path + "/catalog-options"),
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
