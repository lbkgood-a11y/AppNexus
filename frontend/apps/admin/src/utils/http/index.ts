import Axios, { type AxiosRequestConfig } from "axios";
import { i18n } from "@/plugins/i18n";
import type {
  MutationMethods,
  PureHttpMutateOptions,
  PureHttpRequestConfig,
  RequestMethods
} from "./types";
import {
  beginTenantWrite,
  currentTenant,
  reloadTenant
} from "@/utils/tenantContext";

/** 仅用于陈旧请求保护的内存选择，不作为服务端授权；租户切换与组件卸载会清空。 */
let personnelSelection: { personId: string; organizationId: string } | undefined;
window.addEventListener("appnexus:person-selected", ((event: CustomEvent) => {
  personnelSelection = event.detail;
}) as EventListener);

const client = Axios.create({ timeout: 10000, withCredentials: true });

/** 允许展示给用户的安全字段路径格式；拒绝尖括号、空白、协议串及过长路径。 */
const SAFE_FIELD_PATH = /^[a-zA-Z0-9_.\[\]-]{1,120}$/;

/** 统一错误码本地化命名空间搜索顺序；业务模块共用同一解析契约，不再按单模块特判。 */
export const ERROR_CODE_NAMESPACES = [
  "errorMessages.errors",
  "account.validation",
  "productErrors",
  "personnel.codes",
  "masterData.codes",
  "supplyAgreement.codes",
  "businessObject.codes",
  "printing.codes",
  "workflow.codes",
  "organization.errors",
  "administration.errors",
  "menuManagement.errors",
  "roleManagement.errors",
  "dictionary.errors"
] as const;

/** 受控提取后的单条请求字段错误，用于表单定位或结构化字段提示。 */
export interface RequestFieldError {
  field: string;
  code?: string;
}

/** 仅驻留内存的当前会话 CSRF 令牌快照，不写入浏览器持久化存储。 */
let cachedCsrf: { headerName: string; token: string; scope: string } | undefined;
let pendingCsrf: { scope: string; promise: Promise<{ headerName: string; token: string }> } | undefined;

function csrfScope(): string {
  const tenant = currentTenant.value;
  return tenant ? `${tenant.tenantId}:${tenant.memberId}:${tenant.version}` : "";
}

/** 清空内存中的 CSRF 令牌缓存；在会话失效、退出登录、租户切换或 401/403 后立即调用。 */
export function clearCsrfCache(): void {
  cachedCsrf = undefined;
  pendingCsrf = undefined;
}

/**
 * 获取当前会话 CSRF 请求头。
 * 同一会话/租户上下文内复用内存令牌并合并并发探测，401/403、会话清空及租户切换时自动失效。
 *
 * @param forceRefresh 为 true 时忽略内存缓存强制向 `/bff/csrf` 重新读取
 * @returns 可直接合并到请求头的键值对，如 `{ "X-CSRF-TOKEN": "..." }`
 */
export async function csrfHeaders(forceRefresh = false): Promise<Record<string, string>> {
  const scope = csrfScope();
  if (!forceRefresh && cachedCsrf && cachedCsrf.scope === scope) {
    return { [cachedCsrf.headerName]: cachedCsrf.token };
  }
  if (!forceRefresh && pendingCsrf && pendingCsrf.scope === scope) {
    const resolved = await pendingCsrf.promise;
    return { [resolved.headerName]: resolved.token };
  }
  const promise = http
    .request<{ token: string; headerName: string }>("get", "/bff/csrf")
    .then(result => {
      if (csrfScope() === scope) {
        cachedCsrf = { headerName: result.headerName, token: result.token, scope };
      }
      return { headerName: result.headerName, token: result.token };
    })
    .finally(() => {
      if (pendingCsrf?.promise === promise) pendingCsrf = undefined;
    });
  pendingCsrf = { scope, promise };
  const resolved = await promise;
  return { [resolved.headerName]: resolved.token };
}

function safeFieldPath(value: unknown): string | undefined {
  return typeof value === "string" && SAFE_FIELD_PATH.test(value) ? value : undefined;
}

/**
 * 从服务端受控错误体中提取合法的字段路径列表（用于表单行内定位或批量字段提示）。
 * 自动过滤非法或过长路径，不暴露服务端原始诊断文本。
 *
 * @param error Axios 请求异常或其他未知错误
 * @returns 已校验安全的字段错误数组（最多 20 项）
 */
export function extractRequestFieldErrors(error: unknown): RequestFieldError[] {
  if (!Axios.isAxiosError(error)) return [];
  const body = error.response?.data as { code?: unknown; field?: unknown; errors?: unknown } | undefined;
  if (!body || typeof body !== "object") return [];
  const list: RequestFieldError[] = [];
  if (Array.isArray(body.errors)) {
    for (const item of body.errors.slice(0, 20)) {
      if (!item || typeof item !== "object") continue;
      const field = safeFieldPath((item as { field?: unknown }).field);
      if (!field) continue;
      const rawCode = (item as { code?: unknown }).code;
      const code = typeof rawCode === "string" && /^[A-Z][A-Z0-9_]{1,95}$/.test(rawCode) ? rawCode : undefined;
      list.push(code ? { field, code } : { field });
    }
  }
  if (!list.length) {
    const field = safeFieldPath(body.field);
    if (field) {
      const rawCode = body.code;
      const code = typeof rawCode === "string" && /^[A-Z][A-Z0-9_]{1,95}$/.test(rawCode) ? rawCode : undefined;
      list.push(code ? { field, code } : { field });
    }
  }
  return list;
}

/**
 * 提取安全的请求错误文案；不输出请求正文、密码、Token 或服务端堆栈。
 *
 * @param error Axios 请求异常或其他未知错误
 * @returns 面向用户的安全错误文案；取消或 401 场景返回空字符串
 */
export function requestErrorMessage(error: unknown): string {
  const t = i18n.global.t as (key: string, values?: Record<string, string | number>) => string;
  const hasTranslation = i18n.global.te as (key: string) => boolean;

  if (Axios.isCancel(error)) return "";
  if (!Axios.isAxiosError(error)) {
    if (error instanceof Error && /^[A-Z][A-Z0-9_]{1,95}$/.test(error.message)) {
      const key = "printing.codes." + error.message;
      if (hasTranslation(key)) return t(key);
    }
    return t("account.requestFailed");
  }

  const status = error.response?.status;
  const body = error.response?.data as {
    status?: unknown;
    code?: unknown;
    field?: unknown;
    traceId?: unknown;
    errors?: unknown;
    params?: unknown;
    messages?: unknown;
  } | undefined;
  const code = typeof body?.code === "string" && /^[A-Z][A-Z0-9_]{1,95}$/.test(body.code) ? body.code : undefined;
  const active = body?.messages;
  const uiLocale = (i18n.global.locale as unknown as { value?: string } | undefined)?.value;
  const onlineText = active && typeof active === "object"
    ? (active as Record<string, unknown>)[uiLocale === "en" ? "en" : "zh"]
    : undefined;
  const safeOnline = typeof onlineText === "string" && onlineText.length <= 500
    && !/[<>\x00-\x1f]/.test(onlineText) && !onlineText.includes("://")
    ? onlineText
    : undefined;
  const publishedText = safeOnline?.trim() && !/[{}]/.test(safeOnline) ? safeOnline : undefined;
  if (code && ["MFA_STEP_UP_REQUIRED", "MFA_ENROLLMENT_REQUIRED", "MFA_CHALLENGE_INVALID",
    "MFA_UNAVAILABLE", "PASSWORD_RECOVERY_INVALID"].includes(code)) {
    return publishedText ?? t("account.errors." + code);
  }
  if (status === 401) return "";
  if (code && ["PERSON_CONTEXT_REQUIRED", "PERSON_CONTEXT_CHANGED", "PERSON_CONTEXT_INVALID"].includes(code)) {
    return publishedText ?? t("personnel.codes.PERSON_CONTEXT_REQUIRED");
  }
  if (status === 403) return (body?.status === status ? publishedText : undefined) ?? t("account.forbidden");
  if (status === 429) return (body?.status === status ? publishedText : undefined) ?? t("account.rateLimited");
  if (!error.response || (status !== undefined && status >= 500)) {
    const traceId = body?.traceId;
    // 兼容滚动部署期间的旧 UUID，并原样展示可直接查询 Jaeger 的 W3C traceId。
    const canShowReference = typeof traceId === "string" &&
      /^(?:[a-f0-9]{32}|[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/i.test(traceId);
    // 仅服务端已登记的故障响应携带在线文本；诊断编号的验证与附加独立执行。
    if (code && publishedText) {
      return canShowReference ? publishedText + " · " + t("account.errorReference", { traceId }) : publishedText;
    }
    return canShowReference ? t("account.unavailableWithReference", { traceId }) : t("account.unavailable");
  }
  if (code === "INVALID_DISPLAY_NAME") {
    // 仅该错误定义允许 maxLength，参数异常时不渲染不完整的模板。
    const params = body?.params;
    const maxLength = params && typeof params === "object" && "maxLength" in params ? params.maxLength : undefined;
    return typeof maxLength === "number" && Number.isSafeInteger(maxLength) && maxLength > 0 && maxLength <= 1000
      ? (safeOnline && safeOnline.includes("{maxLength}") && !/[{}]/.test(safeOnline.replaceAll("{maxLength}", ""))
          ? safeOnline.replaceAll("{maxLength}", String(maxLength))
          : t("account.invalidDisplayName", { maxLength }))
      : t("account.invalidRequest");
  }
  if (code === "HTTP_INVALID_REQUEST") {
    // 服务端批量字段错误仅展示首个合法字段路径，完整路径可通过 extractRequestFieldErrors 获取。
    const firstField = extractRequestFieldErrors(error)[0]?.field;
    return (publishedText ?? t("account.invalidRequest")) + (firstField ? " (" + firstField + ")" : "");
  }
  if (code) {
    const safePath = safeFieldPath(body?.field);
    const contractKey = "dataContractErrors." + code;
    if (hasTranslation(contractKey)) {
      // field 是独立协议扩展；在线文案只替换描述，字段路径仍按原白名单追加。
      const title = (status === 400 || status === 409) && publishedText ? publishedText : t(contractKey);
      return title + (safePath ? " (" + safePath + ")" : "");
    }
    // 服务端仅为已核对的状态与错误码提供已发布文案；原安全和字段提示仍优先。
    if (status !== undefined && status >= 400 && status < 500 && publishedText) {
      return publishedText + (safePath ? " (" + safePath + ")" : "");
    }
    for (const namespace of ERROR_CODE_NAMESPACES) {
      const key = namespace + "." + code;
      if (hasTranslation(key)) {
        return safePath ? t(key) + " (" + safePath + ")" : t(key);
      }
    }
  }
  return t("account.requestFailed");
}

/**
 * 提取安全错误文案并按业务页提供的字段映射将尾部 `(fieldPath)` 补充为可读字段名。
 *
 * @param error Axios 请求异常或其他未知错误
 * @param resolveLabel 字段路径到展示名的映射函数；返回空时保留原路径
 * @returns 补充字段展示名后的安全错误文案
 */
export function formatErrorWithFieldLabels(
  error: unknown,
  resolveLabel?: (field: string) => string | undefined
): string {
  const message = requestErrorMessage(error);
  if (!message || !resolveLabel) return message;
  return message.replace(/\(([a-zA-Z0-9_.\[\]-]{1,120})\)$/, (_, path: string) => {
    const label = resolveLabel(path);
    return label ? `(${label} / ${path})` : `(${path})`;
  });
}

class PureHttp {
  async request<T>(
    method: RequestMethods,
    url: string,
    param?: AxiosRequestConfig,
    config?: PureHttpRequestConfig
  ): Promise<T> {
    const request = { method, url, ...param, ...config };
    const tenant = currentTenant.value;
    // 不同会话的租户版本可能相同，必须同时比较租户与成员，不能仅比较计数。
    const tenantChanged = () =>
      currentTenant.value?.version !== tenant?.version ||
      currentTenant.value?.tenantId !== tenant?.tenantId ||
      currentTenant.value?.memberId !== tenant?.memberId;
    const business = url.startsWith("/api/");
    if (business && tenant) {
      request.headers = { ...request.headers, "X-Tenant-Context-Version": String(tenant.version) };
    }
    if (business && personnelSelection) {
      request.headers = {
        ...request.headers,
        "X-Person-Id": personnelSelection.personId,
        "X-Person-Organization": personnelSelection.organizationId
      };
    }
    const finish =
      business && url !== "/api/master-data/person/identity" && !["get", "head", "options"].includes(method)
        ? beginTenantWrite()
        : undefined;
    config?.beforeRequestCallback?.(request);
    let response;
    try {
      response = await client.request(request);
    } catch (error) {
      // 下载接口也可能返回 ProblemDetail；只解析至多 16 KiB 的 JSON 错误体，保留原异常与状态。
      if (Axios.isAxiosError(error) && error.response && error.response.data instanceof Blob) {
        const blob = error.response.data;
        const mediaType = blob.type.split(";")[0]?.trim().toLowerCase();
        if (blob.size <= 16 * 1024 && (mediaType === "application/problem+json" || mediaType === "application/json")) {
          try {
            const body: unknown = JSON.parse(await blob.text());
            if (body && typeof body === "object" && !Array.isArray(body)) error.response.data = body;
          } catch {
            // 读取或解析失败仍按原 HTTP 错误走既有反馈。
          }
        }
      }
      // 401 或 403 时立即清空内存 CSRF 缓存，确保下次交互重新向服务端读取最新凭据；不自动重放当前写请求。
      if (Axios.isAxiosError(error) && (error.response?.status === 401 || error.response?.status === 403)) {
        clearCsrfCache();
      }
      // 拒绝响应也属于旧租户结果；不能只拦截成功响应，否则切换后仍会弹出旧业务错误。
      // 401 属于全局会话失效，仍交由下方会话生命周期处理。
      if (business && tenant && tenantChanged() && !(Axios.isAxiosError(error) && error.response?.status === 401)) {
        throw new Axios.CanceledError("Stale tenant error");
      }
      if (business && Axios.isAxiosError(error) && error.response?.data?.code === "TENANT_CONTEXT_CHANGED") {
        // 恢复成功后旧请求按取消处理，避免新页面仍显示旧冲突；写入始终不自动重放。
        clearCsrfCache();
        await reloadTenant();
        throw new Axios.CanceledError("Tenant context recovered");
      }
      // 首次会话探测由路由守卫决定去向；后台其他 401 清理全部展示状态。
      if (
        Axios.isAxiosError(error) &&
        error.response?.status === 401 &&
        (url.startsWith("/bff/") || url.startsWith("/api/")) &&
        url !== "/bff/session"
      ) {
        await (await import("@/utils/sessionLifecycle")).clearSession("expired");
      }
      throw error;
    } finally {
      finish?.();
    }
    // 切换后旧响应不能覆盖新租户页面；请求头不决定服务器租户来源。
    if (business && tenant && tenantChanged()) throw new Axios.CanceledError("Stale tenant response");
    config?.beforeResponseCallback?.(response);
    // 管理写入后立即复核按钮能力；不能把成功前的授权快照继续用于撤权后的交互。
    if (!["get", "head", "options"].includes(method) && (url.startsWith("/bff/platform/") || url.startsWith("/api/access/"))) {
      window.dispatchEvent(new Event("appnexus:authority-changed"));
    }
    return response.data;
  }

  /**
   * 统一状态变更请求入口：自动附带当前会话 CSRF 头及可选幂等键，失败绝不自动重放。
   *
   * @param method HTTP 写方法（post / put / patch / delete）
   * @param url 固定同源 API/BFF 路由
   * @param param Axios 请求参数（data / params / headers / timeout 等）
   * @param options 幂等键及租户稳定性校验选项
   */
  async mutate<T>(
    method: MutationMethods,
    url: string,
    param?: AxiosRequestConfig,
    options?: PureHttpMutateOptions
  ): Promise<T> {
    const tenant = currentTenant.value;
    const csrf = await csrfHeaders();
    if (options?.requireTenantStable && (!tenant || currentTenant.value !== tenant)) {
      throw new Error("Tenant context changed");
    }
    const headers: AxiosRequestConfig["headers"] = {
      ...param?.headers,
      ...csrf,
      ...(options?.idempotencyKey ? { "Idempotency-Key": options.idempotencyKey } : {})
    };
    return this.request<T>(method, url, { ...param, headers }, options?.config);
  }

  post<T, P>(url: string, params?: AxiosRequestConfig<P>, config?: PureHttpRequestConfig) {
    return this.request<T>("post", url, params, config);
  }
  get<T, P>(url: string, params?: AxiosRequestConfig<P>, config?: PureHttpRequestConfig) {
    return this.request<T>("get", url, params, config);
  }
}

export const http = new PureHttp();
