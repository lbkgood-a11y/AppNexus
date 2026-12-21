/** 供应链协议类型；决定适用侧（采购侧、销售侧或双侧）及页面路由归属。 */
export type AgreementType = "PURCHASE" | "SALES" | "TRIPARTITE";

/** 协议列表、详情头、修订及审批轮次共用的记录行契约；字段可见性受服务端字段保护控制。 */
export interface AgreementRow extends Record<string, unknown> {
  /** 协议或子记录 UUID。 */
  id: string;
  /** 协议编号；创建后不可更改。 */
  agreementNo?: string;
  /** 协议类型。 */
  agreementType?: AgreementType;
  /** 生效修订序号；尚未生效时为空或 0。 */
  revisionNo?: number;
  /** 协议生命周期状态（DRAFT / EFFECTIVE / EXPIRED / TERMINATED）。 */
  status?: string;
  /** 协议头乐观锁版本号；所有写命令必须回传最近读取的版本。 */
  version?: number;
  /** 进行中的挂起动作（NONE / CREATE / CHANGE / TERMINATION）。 */
  pendingAction?: string;
  /** 当前审批状态（SUBMITTED / APPROVED / REJECTED / WITHDRAWN）。 */
  approvalState?: string;
  /** 当前审批轮次的流程实例标识；撤回审批时作为工作流实例键。 */
  approvalInstanceId?: string;
}

/** 单个协议修订的完整只读快照（头、明细、结算方式、手工条款）。 */
export interface AgreementRevision {
  header: AgreementRow;
  lines: AgreementRow[];
  settlements: AgreementRow[];
  terms: AgreementRow[];
}

/** 协议详情聚合响应；包含协议头、当前生效修订与当前工作修订。 */
export interface AgreementDetail {
  header: AgreementRow;
  current?: AgreementRevision | null;
  working?: AgreementRevision | null;
}

/** 协议列表查询过滤参数；排序白名单由服务端复核。 */
export interface AgreementFilter {
  /** 协议编号或对方协议号关键词。 */
  keyword?: string;
  /** 生命周期状态筛选。 */
  status?: string;
  /** 生效日期起（ISO YYYY-MM-DD）。 */
  effectiveFrom?: string;
  /** 生效日期止（ISO YYYY-MM-DD）。 */
  effectiveTo?: string;
  /** 排序字段；默认按更新时间倒序。 */
  sort: "agreementNo" | "effectiveDate" | "updatedAt";
}

/** 协议商品明细输入；lineKey 为跨修订稳定标识，新建行留空由服务端生成。 */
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

/** 协议结算方式输入；金额由服务端按侧计算并分摊，前端不提交任何金额。 */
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

/** 协议手工条款输入。 */
export interface AgreementTermInput {
  termLevel?: number;
  termNo?: string;
  title?: string;
  content?: string;
}

/** 协议草稿完整提交契约；保存时整体替换工作修订。 */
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
  /** 变更原因；仅变更草稿可提交，最多 500 字符，提交变更审批时服务端要求非空。 */
  changeReason?: string;
  lines: AgreementLineInput[];
  settlements: AgreementSettlementInput[];
  terms: AgreementTermInput[];
}

/** 下拉选择通用项；仅用于界面候选，最终引用资格由服务端复核。 */
export interface AgreementOption {
  value: string;
  label: string;
}

/** 组织单元下拉项；通过不可变 typeCode 区分法人组织与业务部门。 */
export interface AgreementOrganizationOption extends AgreementOption {
  typeCode: string;
  enabled: boolean;
  localCurrency?: string | null;
}

/** 业务字典条目。 */
export interface AgreementDictionaryItem {
  value: string;
  name: string;
}

/** 编码器候选选项（与 CodingInput 组件契约一致）。 */
export interface AgreementCodingOption {
  encoderKey: string;
  name: string;
}

/** 由宿主注入的供应链协议 API 契约；负责携带可信租户上下文、CSRF 与幂等键。 */
export interface SupplyAgreementApi {
  list(agreementType: AgreementType, filter: AgreementFilter, page: number, pageSize: number): Promise<{ rows: AgreementRow[]; total: number }>;
  detail(id: string): Promise<AgreementDetail>;
  revisions(id: string): Promise<AgreementRow[]>;
  revision(id: string, revisionNo: number): Promise<AgreementRevision>;
  deleteDraft(id: string, version: number): Promise<void>;
  approvals(id: string): Promise<AgreementRow[]>;
  create(draft: AgreementDraftInput, requestId?: string): Promise<{ id: string }>;
  update(id: string, version: number, draft: AgreementDraftInput, requestId?: string): Promise<void>;
  submit(id: string, version: number, requestId: string): Promise<void>;
  change(id: string, version: number, requestId: string): Promise<{ workingRevisionId: string }>;
  discardChange(id: string, version: number, requestId: string): Promise<void>;
  submitChange(id: string, version: number, requestId: string): Promise<void>;
  terminate(id: string, version: number, terminationDate: string, reason: string, requestId: string): Promise<void>;
}

/** 由宿主注入的引用主数据与业务字典查询契约。 */
export interface AgreementOptionsApi {
  organizations(): Promise<AgreementOrganizationOption[]>;
  staff(): Promise<AgreementOption[]>;
  partners(): Promise<AgreementOption[]>;
  products(): Promise<AgreementOption[]>;
  units(): Promise<AgreementOption[]>;
  reportCurrencies(): Promise<{ report1?: string; report2?: string }>;
  agreementNatures(): Promise<AgreementDictionaryItem[]>;
  tradeTypes(): Promise<AgreementDictionaryItem[]>;
  signingTypes(): Promise<AgreementDictionaryItem[]>;
  settlementTimings(): Promise<AgreementDictionaryItem[]>;
  paymentMethods(): Promise<AgreementDictionaryItem[]>;
  dueDateBases(): Promise<AgreementDictionaryItem[]>;
  commissionBases(): Promise<AgreementDictionaryItem[]>;
}

/** 由宿主注入的对象编码候选与发号契约。 */
export interface AgreementCodingApi {
  listOptions(): Promise<AgreementCodingOption[]>;
  issue(key: string, requestId: string): Promise<{ code: string }>;
}

/** ISO 4217 币种候选列表，沿用租户参数页的浏览器标准币种清单。 */
export const AGREEMENT_CURRENCIES: readonly string[] = Intl.supportedValuesOf("currency");

/**
 * 从协议头的正交状态字段推导页面展示状态码；仅用于标签与提示，不改写服务端状态。
 *
 * @param row 协议头记录行
 * @returns 组合后的展示状态码（如 DRAFT、SUBMITTED、CHANGE_DRAFT、TERMINATION_SUBMITTED 等）
 */
export function agreementStatus(row: AgreementRow): string {
  if (row.pendingAction === "CHANGE") {
    return row.approvalState === "SUBMITTED" ? "CHANGE_SUBMITTED" : "CHANGE_DRAFT";
  }
  if (row.pendingAction === "TERMINATION" && row.approvalState === "SUBMITTED") {
    return "TERMINATION_SUBMITTED";
  }
  if (row.status === "DRAFT" && row.approvalState) {
    return row.approvalState;
  }
  return row.status ?? "";
}

/**
 * 将展示状态码映射到 Element Plus 语义标签色。
 *
 * @param code 协议或审批状态码
 * @returns Element Plus Tag 语义类型
 */
export function statusTone(code: string): "success" | "danger" | "warning" | "info" {
  if (["EFFECTIVE", "APPROVED"].includes(code)) return "success";
  if (["TERMINATED", "REJECTED"].includes(code)) return "danger";
  if (["SUBMITTED", "CHANGE_DRAFT", "CHANGE_SUBMITTED", "TERMINATION_SUBMITTED"].includes(code)) return "warning";
  return "info";
}
