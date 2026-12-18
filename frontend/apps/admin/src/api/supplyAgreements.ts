import { http } from "@/utils/http";

export type AgreementType = "PURCHASE" | "SALES" | "TRIPARTITE";

export interface AgreementRow extends Record<string, unknown> {
  id: string;
  agreementNo?: string;
  agreementType?: AgreementType;
  revisionNo?: number;
  status?: string;
  version?: number;
  pendingAction?: string;
  approvalState?: string;
  /** 当前审批轮次的流程实例标识；撤回时作为工作流实例键。 */
  approvalInstanceId?: string;
}

export interface AgreementRevision {
  header: AgreementRow;
  lines: AgreementRow[];
  settlements: AgreementRow[];
  terms: AgreementRow[];
}

export interface AgreementDetail {
  header: AgreementRow;
  current?: AgreementRevision | null;
  working?: AgreementRevision | null;
}

export interface AgreementFilter {
  keyword?: string;
  status?: string;
  effectiveFrom?: string;
  effectiveTo?: string;
  sort: "agreementNo" | "effectiveDate" | "updatedAt";
}

/** 明细输入；lineKey 为跨修订稳定标识，新建行留空由服务端生成。 */
export interface AgreementLineInput {
  lineKey?: string;
  productId?: string;
  unitId?: string;
  quantity?: number;
  customerId?: string;
  purchaseUnitPrice?: number;
  purchaseTaxRate?: number;
  salesUnitPrice?: number;
  salesTaxRate?: number;
  remark?: string;
}

/** 结算方式输入；金额由服务端按侧分摊，前端不提交金额。 */
export interface AgreementSettlementInput {
  side?: string;
  timing?: string;
  paymentMethod?: string;
  dueDateBasis?: string;
  termDays?: number | null;
  expectedDate?: string | null;
  ratio?: number;
  remark?: string;
}

/** 手工条款输入。 */
export interface AgreementTermInput {
  termLevel?: number;
  termNo?: string;
  title?: string;
  content?: string;
}

/** 协议草稿完整内容；保存时整体替换工作修订。 */
export interface AgreementDraftInput {
  agreementNo?: string;
  agreementType?: AgreementType;
  counterAgreementNo?: string;
  agreementNature?: string;
  tradeType?: string;
  signingType?: string;
  companyId?: string;
  departmentId?: string;
  staffId?: string;
  accountingGroupId?: string;
  counterpartyId?: string;
  supplierId?: string;
  customerId?: string;
  signingDate?: string | null;
  signingPlace?: string;
  bidNo?: string;
  effectiveDate?: string | null;
  expiryDate?: string | null;
  currency?: string;
  localRate?: number | null;
  report1Rate?: number | null;
  report2Rate?: number | null;
  commissionCurrency?: string;
  commissionBasis?: string;
  commissionRate?: number | null;
  commissionPartyId?: string;
  remark?: string;
  /** 变更原因，仅变更草稿可提交，最多 500 字符；提交变更审批时服务端要求非空。 */
  changeReason?: string;
  lines: AgreementLineInput[];
  settlements: AgreementSettlementInput[];
  terms: AgreementTermInput[];
}

const root = "/api/supply-agreements";
const item = (id: string) => root + "/" + encodeURIComponent(id);

/** 获取当前会话 CSRF 请求头；所有状态变更请求（含 DELETE）均须携带。 */
async function csrfHeaders(): Promise<Record<string, string>> {
  const csrf = await http.request<{ token: string; headerName: string }>("get", "/bff/csrf");
  return { [csrf.headerName]: csrf.token };
}

/** 所有写入取当前会话 CSRF；失败不自动重放，同一用户命令重试时复用原幂等键。 */
async function write<T>(method: "post" | "put", url: string, data: unknown, requestId: string): Promise<T> {
  return http.request<T>(method, url, {
    data, headers: { ...(await csrfHeaders()), "Idempotency-Key": requestId }
  });
}

/** 三个入口共用真实协议契约。可信租户和会话由统一 HTTP 客户端提供。 */
export const supplyAgreements = {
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
  /** 请求删除已确认的草稿；携带 CSRF 凭据并由服务端复核当前记录权限、状态和乐观版本。 */
  async deleteDraft(id: string, version: number) {
    return http.request<void>("delete", item(id), { params: { version }, headers: await csrfHeaders() });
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
