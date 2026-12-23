import type {
  ProjectDetail,
  ProjectDraftInput,
  ProjectFilter,
  ProjectKind,
  ProjectRow,
  TradeProjectApi
} from "@appnexus/supply-chain/project";
import { http } from "@/utils/http";

const root = "/api/trade-projects";
const item = (id: string) => root + "/" + encodeURIComponent(id);

function write<T>(method: "post" | "put", url: string, data: unknown, requestId: string): Promise<T> {
  return http.mutate<T>(method, url, { data }, { idempotencyKey: requestId });
}

/** 业务项目双菜单共用的真实 HTTP 客户端，所有写入经统一 http.mutate 附带 CSRF 与幂等键。 */
export const tradeProjects: TradeProjectApi = {
  list(projectKind: ProjectKind, filter: ProjectFilter, page: number, pageSize: number) {
    return http.request<{ rows: ProjectRow[]; total: number }>("get", root, {
      params: { projectKind, ...filter, page, pageSize }
    });
  },
  detail(id: string) {
    return http.request<ProjectDetail>("get", item(id));
  },
  revisions(id: string) {
    return http.request<ProjectRow[]>("get", item(id) + "/revisions");
  },
  revision(id: string, revisionNo: number) {
    return http.request("get", item(id) + "/revisions/" + String(revisionNo));
  },
  approvals(id: string) {
    return http.request<ProjectRow[]>("get", item(id) + "/approvals");
  },
  create(draft: ProjectDraftInput, requestId: string = crypto.randomUUID()) {
    return write<{ id: string }>("post", root, draft, requestId);
  },
  update(id: string, version: number, draft: ProjectDraftInput, requestId: string = crypto.randomUUID()) {
    return write<void>("put", item(id) + "?version=" + String(version), draft, requestId);
  },
  deleteDraft(id: string, version: number) {
    return http.mutate<void>("delete", item(id), { params: { version } });
  },
  copyPurLines(id: string, version: number, saleCategory: string | null, replaceExisting: boolean, requestId = crypto.randomUUID()) {
    return write<{ copiedCount: number }>("post", item(id) + ":copy-pur-lines", {
      version,
      saleCategory,
      replaceExisting
    }, requestId);
  },
  submit(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":submit", { version }, requestId);
  },
  change(id: string, version: number, requestId: string) {
    return write<{ workingRevisionId: string }>("post", item(id) + ":change", { version }, requestId);
  },
  discardChange(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":discard-change", { version }, requestId);
  },
  submitChange(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":submit-change", { version }, requestId);
  },
  terminate(id: string, version: number, terminationDate: string, reason: string, requestId: string) {
    return write<void>("post", item(id) + ":terminate", { version, terminationDate, reason }, requestId);
  },
  complete(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":complete", { version }, requestId);
  },
  reopen(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":reopen", { version }, requestId);
  },
  references(businessDate: string, keyword?: string) {
    return http.request<{ rows: ProjectRow[]; total: number }>("get", "/api/trade-project-references", {
      params: { businessDate, keyword, page: 1, pageSize: 100 }
    });
  }
};
