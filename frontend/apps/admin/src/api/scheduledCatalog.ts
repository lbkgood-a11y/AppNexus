import { http } from "@/utils/http";

/** 目录的新建配置，目标编码须实际接通执行器。 */
export interface CatalogDraft {
  code: string;
  nameZh: string;
  nameEn: string;
  targetKey: string;
}

/** 修订号随启停或租户开放变更增加。 */
export interface CatalogEntry {
  id: string;
  draft: CatalogDraft;
  enabled: boolean;
  revision: number;
}

const path = "/bff/platform/scheduled-catalog";

async function write(method: "post" | "put", suffix: string, data: object) {
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  return http.request<CatalogEntry>(method, path + suffix, { data, headers: { [csrf.headerName]: csrf.token } });
}

/** 平台目录维护，写操作使用统一会话 CSRF。 */
export const scheduledCatalogApi = {
  list: (offset: number) => http.request<CatalogEntry[]>("get", path, { params: { offset } }),
  create: (draft: CatalogDraft) => write("post", "", draft),
  enable: (entry: CatalogEntry) => write("put", "/" + entry.id + "/enabled", {
    revision: entry.revision, enabled: !entry.enabled
  }),
  tenants: (id: string) => http.request<string[]>("get", path + "/" + id + "/tenants"),
  open: (entry: CatalogEntry, tenant: string, open: boolean) =>
    write("put", "/" + entry.id + "/tenants/" + tenant, { revision: entry.revision, open }),
  searchTenants: (query: string) => http.request<{items: { id: string; name: string; enabled: boolean }[]}>(
    "get", "/bff/platform/tenants", { params: { page: 1, size: 20, query } }
  )
};
