import type { BusinessDictionary, DictionaryItem, PlatformDictionaryApi, PlatformDictionaryHistoryPage } from "@appnexus/configuration";
import { http } from "@/utils/http";
import { operationGroups } from "./operationGroups";

const base = "/bff/platform/dictionaries";

/** 平台字典写入使用当次可信 CSRF，授权仍由 BFF 逐操作检查。 */
async function write<T>(method: "post" | "put", path: string, data: object): Promise<T> {
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  return http.request<T>(method, base + path, { data, headers: { [csrf.headerName]: csrf.token } });
}

/** 平台共享字典读写适配器，对应统一平台权限及平台专用接口。 */
export const platformDictionaryApi: PlatformDictionaryApi = {
  capabilities: () => operationGroups("platform", {
    read: "PlatformDictionary.list",
    create: "PlatformDictionary.create",
    item_create: "PlatformDictionary.createItem",
    item_update: "PlatformDictionary.renameItem",
    set_status: "PlatformDictionary.setStatus",
    set_item_status: "PlatformDictionary.setItemStatus",
    status_history: "PlatformDictionary.readStatusHistory"
  }),
  list: () => http.request<BusinessDictionary[]>("get", base),
  create: input => write<BusinessDictionary>("post", "", input),
  items: dictionaryId => http.request<DictionaryItem[]>("get", base + "/" + encodeURIComponent(dictionaryId) + "/items"),
  createItem: (dictionaryId, input) =>
    write<DictionaryItem>("post", "/" + encodeURIComponent(dictionaryId) + "/items", input),
  renameItem: (dictionaryId, itemId, input) =>
    write<void>("put", "/" + encodeURIComponent(dictionaryId) + "/items/" + encodeURIComponent(itemId) + "/name", input),
  setStatus: (dictionaryId, itemId, input) => write<void>("put", "/" + encodeURIComponent(dictionaryId)
    + (itemId ? "/items/" + encodeURIComponent(itemId) : "") + "/status", input),
  history: (dictionaryId, itemId, page, size) => http.request<PlatformDictionaryHistoryPage>(
    "get", base + "/" + encodeURIComponent(dictionaryId) + "/status-history", { params: { itemId, page, size } }
  )
};
