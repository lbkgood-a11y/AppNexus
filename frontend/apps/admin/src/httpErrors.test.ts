import Axios, { AxiosError, CanceledError } from "axios";
import { afterEach, describe, expect, it, vi } from "vitest";
const language = vi.hoisted(() => ({ value: "zh" }));
const transport = vi.hoisted(() => ({ request: vi.fn(), finish: vi.fn(), clearSession: vi.fn() }));
// 请求模块在导入时注册浏览器事件；本组仅验证协议，使用最小事件宿主。
vi.hoisted(() => { vi.stubGlobal("window", new EventTarget()); });
vi.mock("axios", async importOriginal => {
  const original = await importOriginal<typeof import("axios")>();
  return { ...original, default: { ...original.default, create: () => ({ request: transport.request }) } };
});
vi.mock("@/plugins/i18n", () => ({ i18n: { global: { locale: language, t: (key: string) => key, te: (key: string) => key === "dataContractErrors.DATA_FIELD_TYPE_INVALID" || key === "supplyAgreement.codes.AGREEMENT_INVALID" } } }));
vi.mock("@/utils/tenantContext", async () => {
  const { shallowRef } = await import("vue");
  return { currentTenant: shallowRef(), beginTenantWrite: () => transport.finish, reloadTenant: vi.fn() };
});
vi.mock("@/utils/sessionLifecycle", () => ({ clearSession: transport.clearSession }));
import { currentTenant, reloadTenant } from "@/utils/tenantContext";
import {
  clearCsrfCache,
  csrfHeaders,
  extractRequestFieldErrors,
  formatErrorWithFieldLabels,
  http,
  requestErrorMessage
} from "@/utils/http";

/** 构造协议错误，验证客户端边界；不代表真实服务端已返回该错误。 */
function failure(status?: number, code?: string): AxiosError {
  return new AxiosError("internal diagnostic", undefined, undefined, undefined,
    status ? { status, data: { code }, statusText: "", headers: {}, config: { headers: {} } } as any : undefined);
}
describe("请求异常协议边界", () => {
  it("租户恢复成功后静默取消旧写入且不重放", async () => {
    vi.mocked(reloadTenant).mockResolvedValueOnce();
    transport.request.mockRejectedValueOnce(failure(409, "TENANT_CONTEXT_CHANGED"));
    await expect(http.request("post", "/api/acceptance")).rejects.toSatisfy(Axios.isCancel);
    expect(reloadTenant).toHaveBeenCalledTimes(1);
    expect(transport.request).toHaveBeenCalledTimes(1);
    expect(transport.finish).toHaveBeenCalledTimes(1);
  });
  it("租户恢复失败向调用方传播且不重放请求", async () => {
    const unavailable = failure(503);
    vi.mocked(reloadTenant).mockRejectedValueOnce(unavailable);
    transport.request.mockRejectedValueOnce(failure(409, "TENANT_CONTEXT_CHANGED"));
    await expect(http.request("get", "/api/acceptance")).rejects.toBe(unavailable);
    expect(transport.request).toHaveBeenCalledTimes(1);
  });
  afterEach(() => { language.value = "zh"; currentTenant.value = undefined; clearCsrfCache(); vi.clearAllMocks(); });
  it.each([[403, "account.forbidden"], [429, "account.rateLimited"], [503, "account.unavailable"]])("HTTP %s 映射受控文案", (status, key) => {
    expect(requestErrorMessage(failure(status as number))).toBe(key);
  });
  it("未知错误码使用通用提示，忽略响应中的原始说明", () => {
    const error = failure(400, "UNKNOWN_DOMAIN_FAILURE");
    if (error.response) error.response.data = { code: "UNKNOWN_DOMAIN_FAILURE", detail: "internal SQL" };
    expect(requestErrorMessage(error)).toBe("account.requestFailed");
  });

  it("按错误定义检验多语言参数，拒绝非法类型", () => {
    const error = failure(400, "INVALID_DISPLAY_NAME");
    if (error.response) error.response.data = { code: "INVALID_DISPLAY_NAME", params: { maxLength: 100 } };
    expect(requestErrorMessage(error)).toBe("account.invalidDisplayName");
    if (error.response) error.response.data = { code: "INVALID_DISPLAY_NAME", params: { maxLength: "100" } };
    expect(requestErrorMessage(error)).toBe("account.invalidRequest");
  });

  it("使用已发布双语文案，并在模板不安全或不兼容时回退", () => {
    const error = failure(400, "INVALID_DISPLAY_NAME");
    const response = error.response!;
    response.data = { code: "INVALID_DISPLAY_NAME", params: { maxLength: 100 },
      messages: { zh: "名称上限 {maxLength}", en: "Name limit {maxLength}" } };
    expect(requestErrorMessage(error)).toBe("名称上限 100");
    language.value = "en";
    expect(requestErrorMessage(error)).toBe("Name limit 100");
    response.data = { code: "INVALID_DISPLAY_NAME", params: { maxLength: 100 },
      messages: { zh: "名称上限 {maxLength}", en: "<i>{maxLength}</i>" } };
    expect(requestErrorMessage(error)).toBe("account.invalidDisplayName");
  });

  it("已迁移的普通业务码使用在线文案，字段和权限错误保留原提示优先级", () => {
    const error = failure(400, "INVALID_EMAIL");
    error.response!.data = { code: "INVALID_EMAIL", messages: { zh: "核对邮箱", en: "Check your email" } };
    expect(requestErrorMessage(error)).toBe("核对邮箱");
    language.value = "en";
    expect(requestErrorMessage(error)).toBe("Check your email");
    const denied = failure(403, "INVALID_EMAIL");
    denied.response!.data = error.response!.data;
    expect(requestErrorMessage(denied)).toBe("account.forbidden");
    error.response!.data = { code: "INVALID_EMAIL", messages: { zh: "核对邮箱", en: "Missing {parameter}" } };
    expect(requestErrorMessage(error)).toBe("account.requestFailed");
  });

  it.each<[number, string]>([[403, "HTTP_ACCESS_DENIED"], [429, "HTTP_RATE_LIMITED"], [401, "SESSION_EXPIRED"]])(
    "安全状态 %s 保留会话处理并消费对应响应文案", (status, code) => {
      const response = failure(status, code);
      response.response!.data = { status, code, messages: { zh: "安全提示", en: "Security notice" } };
      language.value = "en";
      expect(requestErrorMessage(response)).toBe(status === 401 ? "" : "Security notice");
    }
  );
  it("PDF 下载失败仍解析现有 ProblemDetail 和已发布文案", async () => {
    const error = failure(404, "PRINT_PDF_NOT_FOUND");
    error.response!.data = new Blob([JSON.stringify({ code: "PRINT_PDF_NOT_FOUND",
      messages: { zh: "请刷新打印任务", en: "Refresh the print job" } })], { type: "application/problem+json" });
    transport.request.mockRejectedValueOnce(error);
    await expect(http.request("get", "/api/printing/jobs/example/pdf", { responseType: "blob" })).rejects.toBe(error);
    expect(requestErrorMessage(error)).toBe("请刷新打印任务");
  });

  it("数据契约错误在线文案保留原受控字段路径", () => {
    const error = failure(400, "DATA_FIELD_TYPE_INVALID");
    error.response!.data = { code: "DATA_FIELD_TYPE_INVALID", field: "lines[0].quantity",
      messages: { zh: "请核对字段类型", en: "Check the field type" } };
    expect(requestErrorMessage(error)).toBe("请核对字段类型 (lines[0].quantity)");
    error.response!.data = { ...error.response!.data as object, field: "<script>" };
    expect(requestErrorMessage(error)).toBe("请核对字段类型");
  });

  it("已登记的依赖不可用文案保留受控关联编号", () => {
    const error = failure(503, "PRINT_STORAGE_UNAVAILABLE");
    error.response!.data = { code: "PRINT_STORAGE_UNAVAILABLE",
      traceId: "e0373124-a175-4dff-acbb-6b5b0370714e",
      messages: { zh: "打印暂时不可用", en: "Printing is temporarily unavailable" } };
    expect(requestErrorMessage(error)).toBe("打印暂时不可用 · account.errorReference");
    error.response!.data = { ...error.response!.data as object, traceId: "internal-stack" };
    expect(requestErrorMessage(error)).toBe("打印暂时不可用");
    error.response!.data = { ...error.response!.data as object, messages: { zh: "<b>错误</b>" } };
    expect(requestErrorMessage(error)).toBe("account.unavailable");
  });

  it("系统故障只显示通过格式校验的关联编号", () => {
    const error = failure(500, "HTTP_SYSTEM_FAILURE");
    if (error.response) error.response.data = { traceId: "f81d4fae-7dec-49e0-a765-00a0c91e6bf6" };
    expect(requestErrorMessage(error)).toBe("account.unavailableWithReference");
    if (error.response) error.response.data = { traceId: "f81d4fae7dec49e0a76500a0c91e6bf6" };
    expect(requestErrorMessage(error)).toBe("account.unavailableWithReference");
    if (error.response) error.response.data = { traceId: "untrusted" };
    expect(requestErrorMessage(error)).toBe("account.unavailable");
  });

  it("取消静默，401交由会话，MFA保留专用引导", () => {
    expect(requestErrorMessage(new CanceledError())).toBe("");
    expect(requestErrorMessage(failure(401))).toBe("");
    expect(requestErrorMessage(failure(403, "MFA_STEP_UP_REQUIRED"))).toBe("account.errors.MFA_STEP_UP_REQUIRED");
  });
  it("网络或写入超时不自动重放，写入计数始终释放", async () => {
    transport.request.mockRejectedValueOnce(new AxiosError("timeout", "ECONNABORTED"));
    await expect(http.request("post", "/api/acceptance")).rejects.toThrow("timeout");
    expect(transport.request).toHaveBeenCalledTimes(1);
    expect(transport.finish).toHaveBeenCalledTimes(1);
    expect(transport.clearSession).not.toHaveBeenCalled();
    expect(requestErrorMessage(failure())).toBe("account.unavailable");
  });
  it.each([true, false])("租户切换后在途请求静默：成功响应=%s", async success => {
    currentTenant.value = { tenantId: "a", memberId: "m", name: "A", version: 1 };
    let settle!: (value: any) => void;
    transport.request.mockImplementationOnce(() => new Promise((resolve, reject) => { settle = success ? resolve : reject; }));
    const pending = http.request("get", "/api/acceptance");
    currentTenant.value = { tenantId: "b", memberId: "n", name: "B", version: 2 };
    settle(success ? { data: [] } : failure(409, "ROLE_CHANGED"));
    await expect(pending).rejects.toSatisfy(Axios.isCancel);
  });
  it("不同租户版本相同时仍丢弃旧响应", async () => {
    currentTenant.value = { tenantId: "a", memberId: "m", name: "A", version: 1 };
    transport.request.mockImplementationOnce(() => {
      currentTenant.value = { tenantId: "b", memberId: "n", name: "B", version: 1 };
      return Promise.resolve({ data: ["old"] });
    });
    await expect(http.request("get", "/api/acceptance")).rejects.toSatisfy(Axios.isCancel);
  });
  it("供应链协议错误码映射翻译并保留受控字段路径", () => {
    const error = failure(400, "AGREEMENT_INVALID");
    error.response!.data = { code: "AGREEMENT_INVALID", field: "lines[0].purchase.taxRate" };
    expect(requestErrorMessage(error)).toBe("supplyAgreement.codes.AGREEMENT_INVALID (lines[0].purchase.taxRate)");
    error.response!.data = { code: "AGREEMENT_INVALID", field: "<script>" };
    expect(requestErrorMessage(error)).toBe("supplyAgreement.codes.AGREEMENT_INVALID");
  });
  it("401即使来自旧租户仍执行会话清理且只发一次请求", async () => {
    currentTenant.value = { tenantId: "a", memberId: "m", name: "A", version: 1 };
    transport.request.mockImplementationOnce(() => {
      currentTenant.value = { tenantId: "b", memberId: "n", name: "B", version: 2 };
      return Promise.reject(failure(401));
    });
    await expect(http.request("get", "/api/acceptance")).rejects.toBeInstanceOf(AxiosError);
    expect(transport.clearSession).toHaveBeenCalledWith("expired");
    expect(transport.request).toHaveBeenCalledTimes(1);
  });
  it("统一 http.mutate 在同租户作用域内复用内存 CSRF 并合并并发读取，403 后立即失效缓存", async () => {
    currentTenant.value = { tenantId: "a", memberId: "m", name: "A", version: 1 };
    transport.request
      .mockResolvedValueOnce({ data: { headerName: "X-CSRF-TOKEN", token: "tok-1" } })
      .mockResolvedValueOnce({ data: { ok: 1 } })
      .mockResolvedValueOnce({ data: { ok: 2 } })
      .mockRejectedValueOnce(failure(403, "HTTP_ACCESS_DENIED"))
      .mockResolvedValueOnce({ data: { headerName: "X-CSRF-TOKEN", token: "tok-2" } });

    const [h1, h2] = await Promise.all([csrfHeaders(), csrfHeaders()]);
    expect(h1).toEqual({ "X-CSRF-TOKEN": "tok-1" });
    expect(h2).toEqual({ "X-CSRF-TOKEN": "tok-1" });
    expect(transport.request).toHaveBeenCalledTimes(1);

    await http.mutate("post", "/api/items", { data: { name: "x" } }, { idempotencyKey: "k-1" });
    await http.mutate("delete", "/api/items/1");
    expect(transport.request).toHaveBeenCalledTimes(3);
    expect(transport.request.mock.calls[1][0].headers).toMatchObject({
      "X-CSRF-TOKEN": "tok-1",
      "Idempotency-Key": "k-1"
    });
    expect(transport.request.mock.calls[2][0].headers).toMatchObject({ "X-CSRF-TOKEN": "tok-1" });

    // 403 清空缓存但不自动重放原写请求
    await expect(http.mutate("post", "/api/items", { data: {} })).rejects.toBeInstanceOf(AxiosError);
    expect(transport.request).toHaveBeenCalledTimes(4);

    // 下次请求重新获取 CSRF
    const refreshed = await csrfHeaders();
    expect(refreshed).toEqual({ "X-CSRF-TOKEN": "tok-2" });
    expect(transport.request).toHaveBeenCalledTimes(5);
  });
  it("extractRequestFieldErrors 与 formatErrorWithFieldLabels 过滤非法路径并补充中文字段名", () => {
    const batch = failure(400, "HTTP_INVALID_REQUEST");
    batch.response!.data = {
      code: "HTTP_INVALID_REQUEST",
      errors: [
        { field: "lines[0].quantity", code: "POSITIVE" },
        { field: "<script>alert(1)</script>", code: "BAD" },
        { field: "effectiveDate" }
      ]
    };
    expect(extractRequestFieldErrors(batch)).toEqual([
      { field: "lines[0].quantity", code: "POSITIVE" },
      { field: "effectiveDate" }
    ]);
    expect(formatErrorWithFieldLabels(batch, path => (path === "lines[0].quantity" ? "数量" : undefined))).toBe(
      "account.invalidRequest (数量 / lines[0].quantity)"
    );
  });
});
