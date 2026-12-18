import type {
  AgreementDetail,
  AgreementDraftInput,
  AgreementFilter,
  AgreementLineInput,
  AgreementRevision,
  AgreementRow,
  AgreementSettlementInput,
  AgreementTermInput,
  AgreementType,
  SupplyAgreementApi
} from "@appnexus/supply-chain";
import { http } from "@/utils/http";

export type {
  AgreementDetail,
  AgreementDraftInput,
  AgreementFilter,
  AgreementLineInput,
  AgreementRevision,
  AgreementRow,
  AgreementSettlementInput,
  AgreementTermInput,
  AgreementType
};

const root = "/api/supply-agreements";
const item = (id: string) => root + "/" + encodeURIComponent(id);

/** 读取当前会话 CSRF 令牌头，用于所有非幂等和变更状态请求。 */
async function csrfHeaders(): Promise<Record<string, string>> {
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  return { [csrf.headerName]: csrf.token };
}

/** 所有写入取当前会话 CSRF；失败不自动重放，同一用户命令重试时复用原幂等键。 */
async function write<T>(method: "post" | "put", url: string, data: unknown, requestId: string): Promise<T> {
  const headers = await csrfHeaders();
  return http.request<T>(method, url, {
    data,
    headers: { ...headers, "Idempotency-Key": requestId }
  });
}

/** 三个入口共用真实协议契约。可信租户和会话由统一 HTTP 客户端提供。 */
export const supplyAgreements: SupplyAgreementApi = {
  /** 页码从 1 开始，分页和筛选由服务端按当前授权范围执行。 */
  list(agreementType: AgreementType, filter: AgreementFilter, page: number, pageSize: number) {
    return http.request<{ rows: AgreementRow[]; total: number }>("get", root,
      { params: { agreementType, ...filter, page, pageSize } });
  },
  /** 读取允许访问的当前版和工作版。 */
  detail(id: string) {
    return http.request<AgreementDetail>("get", item(id));
  },
  /** 按协议标识读取已编号的历史版本。 */
  revisions(id: string) {
    return http.request<AgreementRow[]>("get", item(id) + "/revisions");
  },
  /** 读取一个版本不可变的内容快照。 */
  revision(id: string, revisionNo: number) {
    return http.request<AgreementRevision>("get", item(id) + "/revisions/" + String(revisionNo));
  },
  /** 请求删除已确认的草稿；携带 CSRF 令牌，服务端复核当前记录权限、状态和乐观版本。 */
  async deleteDraft(id: string, version: number) {
    const headers = await csrfHeaders();
    return http.request<void>("delete", item(id), { params: { version }, headers });
  },
  /** 读取当前主体获准查看的审批轮次。 */
  approvals(id: string) {
    return http.request<AgreementRow[]>("get", item(id) + "/approvals");
  },
  /** 新建协议草稿；金额由服务端计算并返回新协议标识。 */
  create(draft: AgreementDraftInput, requestId: string = crypto.randomUUID()) {
    return write<{ id: string }>("post", root, draft, requestId);
  },
  /** 整体替换工作修订内容；version 为最近一次读取的乐观版本。 */
  update(id: string, version: number, draft: AgreementDraftInput, requestId: string = crypto.randomUUID()) {
    return write<void>("put", item(id) + "?version=" + String(version), draft, requestId);
  },
  /**
   * 提交新建审批。冻结、审批轮次和流程实例在服务端同一事务内完成；
   * requestId 为同一次用户命令的幂等键，失败后显式重试时须复用。
   */
  submit(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":submit", { version }, requestId);
  },
  /** 以当前生效修订为依据发起变更或续期，返回新变更草稿的修订标识。 */
  change(id: string, version: number, requestId: string) {
    return write<{ workingRevisionId: string }>("post", item(id) + ":change", { version }, requestId);
  },
  /** 放弃未在审批中的变更草稿；当前生效修订不受影响。 */
  discardChange(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":discard-change", { version }, requestId);
  },
  /** 提交变更审批；变更原因须已随草稿保存。 */
  submitChange(id: string, version: number, requestId: string) {
    return write<void>("post", item(id) + ":submit-change", { version }, requestId);
  },
  /** 提交终止审批；终止日期须在租户业务当日与生效修订失效日之间（含两端）。 */
  terminate(id: string, version: number, terminationDate: string, reason: string, requestId: string) {
    return write<void>("post", item(id) + ":terminate", { version, terminationDate, reason }, requestId);
  }
};
