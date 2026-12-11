import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { nextTick, type DirectiveBinding, type ObjectDirective, type VNode } from "vue";

const state = vi.hoisted(() => ({ request: vi.fn(), tenant: { value: undefined as { tenantId: string; memberId?: string; version?: number } | undefined } }));
vi.mock("@/utils/http", () => ({ http: { request: state.request } }));
vi.mock("@/utils/tenantContext", async () => {
  const { shallowRef } = await import("vue");
  state.tenant = shallowRef();
  return { currentTenant: state.tenant };
});
import { canPublishOperation, operation, setOperationRefreshSeconds } from "./index";

let release: (() => void) | undefined;
/** 无浏览器凭据或真实 API 的指令生命周期验证，重点检查默认拒绝和撤权后响应。 */
beforeEach(() => {
  vi.useFakeTimers(); setOperationRefreshSeconds(0); state.request.mockReset(); state.tenant.value = undefined;
  vi.stubGlobal("window", new EventTarget()); vi.stubGlobal("location", { hash: "#/platform/users", pathname: "/" });
});
afterEach(() => { release?.(); release = undefined; vi.useRealTimers(); vi.unstubAllGlobals(); });
async function settle() { await Promise.resolve(); await Promise.resolve(); await nextTick(); await Promise.resolve(); await nextTick(); }
function mount(code: string) {
  const element = { style: { display: "" } } as HTMLElement;
  const directive = operation as ObjectDirective<HTMLElement, string>;
  const binding = { value: code } as DirectiveBinding<string>;
  const node = {} as VNode<unknown, HTMLElement>;
  directive.beforeMount?.(element, binding, node, null);
  directive.mounted?.(element, binding, node, null);
  release = () => directive.unmounted?.(element, binding, node, null);
  return element;
}
it("hides before capability proof and removes access after authority changes", async () => {
  state.request.mockResolvedValue(["Account.revokeSessions"]);
  const element = mount("Account.revokeSessions"); expect(element.style.display).toBe("none");
  await settle(); expect(element.style.display).toBe("");
  state.request.mockResolvedValue([]); window.dispatchEvent(new Event("appnexus:authority-changed"));
  await settle(); expect(element.style.display).toBe("none");
});
it("does not restore all buttons when capability read fails", async () => {
  state.request.mockRejectedValue(new Error("unavailable")); const element = mount("Account.create");
  await settle(); expect(element.style.display).toBe("none");
});
it("uses actual tenant role update permission for status and retains alternatives", async () => {
  vi.stubGlobal("location", { hash: "#/access/roles", pathname: "/" }); state.tenant.value = { tenantId: "tenant-a" };
  state.request.mockResolvedValue(["TenantRole.setStatus"]); const element = mount("@role:enable");
  await settle(); expect(element.style.display).toBe("");
  expect(state.request).toHaveBeenCalledWith("get", "/api/operation-decisions");
});
it("rejects a previous account's late capability response after logout", async () => {
  let resolve!: (codes: string[]) => void;
  state.request.mockImplementation(() => new Promise<string[]>(done => { resolve = done; }));
  const element = mount("Account.create");
  window.dispatchEvent(new Event("appnexus:session-ended"));
  resolve(["Account.create"]); await settle();
  expect(element.style.display).toBe("none");
});
it("rejects unknown operation identities and retains OR alternatives", async () => {
  state.request.mockResolvedValue(["NavigationMenu.create"]);
  const element = mount("Unknown.operation|NavigationMenu.create");
  await settle(); expect(element.style.display).toBe("");
  state.request.mockResolvedValue(["configuration.menu:create"]);
  window.dispatchEvent(new Event("appnexus:authority-changed"));
  await settle(); expect(element.style.display).toBe("none");
});
it("reads self and tenant contexts separately on the account page", async () => {
  vi.stubGlobal("location", { hash: "#/account/profile", pathname: "/" });
  state.tenant.value = { tenantId: "tenant-a" };
  state.request.mockImplementation((_method:string,path:string)=>Promise.resolve(path.startsWith('/bff/') ? ['Account.mfaEnroll'] : ['TenantParameter.save']));
  const element = mount("Account.mfaEnroll");
  await settle(); expect(element.style.display).toBe("");
  expect(state.request).toHaveBeenCalledWith("get", "/bff/operation-decisions");
  expect(state.request).toHaveBeenCalledWith("get", "/api/operation-decisions");
});

/** 验证默认关闭、自定义间隔立即生效与关闭后的请求停止。 */
it("polls only when explicitly enabled", async () => {
  state.request.mockResolvedValue(["Account.create"]);
  const element = mount("Account.create"); await settle();
  const initial = state.request.mock.calls.length;
  await vi.advanceTimersByTimeAsync(120000);
  expect(state.request).toHaveBeenCalledTimes(initial);
  setOperationRefreshSeconds(60);
  await vi.advanceTimersByTimeAsync(60000);
  expect(state.request).toHaveBeenCalledTimes(initial + 1);
  expect(element.style.display).toBe("");
  setOperationRefreshSeconds(0);
  await vi.advanceTimersByTimeAsync(120000);
  expect(state.request).toHaveBeenCalledTimes(initial + 1);
});
/** 同域复核保留展示，确认读取失败后默认拒绝，不降低 API 的鉴权要求。 */
it("preserves buttons during recheck and hides on failure", async () => {
  state.request.mockResolvedValue(["Account.create"]);
  const element = mount("Account.create"); await settle();
  let reject!: (error: Error) => void;
  state.request.mockImplementation(() => new Promise((_resolve, fail) => { reject = fail; }));
  window.dispatchEvent(new Event("focus")); await settle();
  expect(element.style.display).toBe("");
  reject(new Error("unavailable")); await settle();
  expect(element.style.display).toBe("none");
});

/** 新页面必须独立取证，旧请求成功或失败均不能改变新页面的按钮。 */
it.each([true, false])("reloads capabilities after remount while an old request is pending: %s", async success => {
  let resolve!: (codes: string[]) => void;
  let reject!: (reason: Error) => void;
  state.request.mockImplementationOnce(() => new Promise<string[]>((done, fail) => { resolve = done; reject = fail; }));
  mount("Account.create"); release?.(); release = undefined;
  state.request.mockResolvedValue(["Account.create"]);
  const current = mount("Account.create"); await settle();
  expect(state.request).toHaveBeenCalledTimes(2);
  expect(current.style.display).toBe("");
  if (success) resolve([]); else reject(new Error("old failure"));
  await settle(); expect(current.style.display).toBe("");
});

/** 租户状态恢复时不依赖焦点事件或轮询，立即重新取得统一操作结果。 */
it("loads tenant permissions when the tenant becomes available", async () => {
  vi.stubGlobal("location", { hash: "#/access/roles", pathname: "/" });
  state.request.mockRejectedValueOnce(new Error("tenant required"));
  const element = mount("TenantRole.create"); await settle();
  expect(element.style.display).toBe("none");
  state.request.mockResolvedValue(["TenantRole.create"]);
  state.tenant.value = { tenantId: "tenant-a" };
  await settle(); expect(element.style.display).toBe("");
  expect(state.request).toHaveBeenCalledTimes(2);
});

/** 同一租户的新版本也必须重新取证，旧版本的失败不得清空新快照。 */
it("refreshes same-tenant version changes without accepting the old failure", async () => {
  vi.stubGlobal("location", { hash: "#/access/roles", pathname: "/" });
  state.tenant.value = { tenantId: "a", memberId: "m", version: 1 };
  let reject!: (error: Error) => void;
  state.request.mockImplementationOnce(() => new Promise((_done, fail) => { reject = fail; }));
  const element = mount("TenantRole.create");
  state.request.mockResolvedValue(["TenantRole.create"]);
  state.tenant.value = { tenantId: "a", memberId: "m", version: 2 };
  await settle(); expect(element.style.display).toBe("");
  reject(new Error("old version")); await settle();
  expect(element.style.display).toBe("");
  expect(state.request).toHaveBeenCalledTimes(2);
});

/** 组合发布不能将按钮的任一授权误当成全体授权。 */
it("checks every publication dependency and rejects stale tenant decisions", async () => {
  vi.stubGlobal("location", { hash: "#/business-objects/workbench", pathname: "/" });
  state.tenant.value = { tenantId: "a", version: 1 };
  state.request.mockResolvedValue(["BusinessObject.publishCreation"]);
  mount("BusinessObject.publishCreation|BusinessObject.publishOperations");
  expect(canPublishOperation("BusinessObject.publishCreation")).toBe(false);
  await settle();
  expect(canPublishOperation("BusinessObject.publishCreation")).toBe(true);
  expect(canPublishOperation("BusinessObject.publishOperations")).toBe(false);
  state.tenant.value = { tenantId: "b", version: 2 };
  expect(canPublishOperation("BusinessObject.publishCreation")).toBe(false);
});
