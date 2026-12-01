import { http } from "@/utils/http";

/** 同一版本的简体中文与英文纯文本。 */
export interface ErrorTemplates { zh: string; en: string }
export interface ErrorDraft { version: number; templates: ErrorTemplates }
export interface ErrorRevision { version: number; templates: ErrorTemplates; actor: string; at: string }
export interface ErrorMessageEntry {
  code: string; owner: string; category: string; status: number;
  modules: string[]; categories: string[]; statuses: number[]; parametersKnown: boolean;
  parameters: string[]; draft: ErrorDraft | null; publishedVersion: number | null; history: ErrorRevision[];
}

const endpoint = "/bff/platform/error-messages";

/** 读取经统一平台权限限制的目录摘要。 */
export const listErrorMessages = () => http.request<ErrorMessageEntry[]>("get", endpoint, { params: { summary: true } });

/** 只在进入编辑时读取所选错误的草稿和发布历史。 */
export const readErrorMessage = (code: string) =>
  http.request<ErrorMessageEntry[]>("get", endpoint, { params: { code } });

async function mutate<T>(method: "put" | "post", code: string, action: string, data?: object, params?: object) {
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  return http.request<T>(method, endpoint + "/" + encodeURIComponent(code) + "/" + action,
    { data, params, headers: { [csrf.headerName]: csrf.token } });
}

/** 保存返回新的并发版本，保持已发布文本。 */
export const saveErrorMessage = (code: string, draft: ErrorDraft) => mutate<ErrorDraft>("put", code, "draft", draft);
/** 用固定安全样值预览双语草稿。 */
export const previewErrorMessage = (code: string, templates: ErrorTemplates) => mutate<ErrorTemplates>("post", code, "preview", templates);
/** 提交已保存的并发版本，两种语言同一笔事务生效。 */
export const publishErrorMessage = (code: string, version: number) => mutate<void>("post", code, "publish", undefined, { version });
/** 将历史版本按当前契约恢复为新的发布。 */
export const rollbackErrorMessage = (code: string, version: number, revision: number) =>
  mutate<void>("post", code, "rollback", { version, revision });
