/**
 * 供应链业务项目前端模块公开类型与纯展示工具（零宿主 @/ 依赖）。
 */

/** 项目形态：以销定购 / 以购定销（含统购分销）。 */
export type ProjectKind = "SALE_FOR_BUY" | "BUY_FOR_SALE";

/** 业务模式。 */
export type ProjectMode = "BUY_FOR_SALE" | "SALE_FOR_BUY" | "CENTRAL_DIST";

/** 结构化业务要素编码。 */
export const PROJECT_ELEMENTS = [
  "DOMESTIC_PURCHASE",
  "IMPORT_PURCHASE",
  "DELEGATION_IMPORT_PURCHASE",
  "DOMESTIC_SALE",
  "EXPORT_SALE"
] as const;

export type ProjectElement = (typeof PROJECT_ELEMENTS)[number];

/** 采购明细类别（显式涵盖 PUR121 代理进口）。 */
export const PUR_CATEGORIES = ["PUR110", "PUR120", "PUR121"] as const;

/** 销售明细类别。 */
export const SALE_CATEGORIES = ["SALE110", "SALE120"] as const;

/** 业务模式选项。 */
export const PROJECT_MODES: readonly ProjectMode[] = ["BUY_FOR_SALE", "SALE_FOR_BUY", "CENTRAL_DIST"];

/** 通用项目记录行契约。 */
export interface ProjectRow extends Record<string, unknown> {
  id: string;
  projectNo?: string;
  projectKind?: ProjectKind;
  projectName?: string;
  projectMode?: ProjectMode;
  tradeType?: string;
  status?: string;
  pendingAction?: string;
  approvalState?: string;
  approvalInstanceId?: string;
  revisionNo?: number;
  version?: number;
}

/** 单个项目修订快照。 */
export interface ProjectRevision {
  header: ProjectRow;
  purLines: ProjectRow[];
  saleLines: ProjectRow[];
}

/** 项目详情响应。 */
export interface ProjectDetail {
  header: ProjectRow;
  current?: ProjectRevision | null;
  working?: ProjectRevision | null;
}

/** 列表筛选条件。 */
export interface ProjectFilter {
  keyword?: string;
  status?: string;
  tradeType?: string;
  effectiveFrom?: string;
  effectiveTo?: string;
  sort: "updatedAt" | "projectNo";
}

/** 采/销规划明细输入。 */
export interface ProjectLineInput {
  lineKey?: string;
  detailCategory: string;
  linkedSaleLineKey?: string | null;
  linkedPurLineKey?: string | null;
  productId?: string;
  hsCode?: string;
  isSample?: boolean;
  expectDeliveryDate?: string | null;
  contractQty?: number;
  contractUnitId?: string;
  standardUnitId?: string;
  conversionRate?: number;
  taxPrice?: number;
  vatRate?: number;
  brightCmsRate?: number | null;
  darkCmsRate?: number | null;
  fobAmt?: number | null;
  cifAmt?: number | null;
  batchNo?: string;
  produceDate?: string | null;
  invalidDate?: string | null;
  remark?: string;
}

/** 项目草稿完整提交契约（报告币 1/2 按 Q11 人工录入）。 */
export interface ProjectDraftInput {
  projectNo?: string;
  projectKind?: ProjectKind;
  parentProjectId?: string | null;
  projectName?: string;
  projectDate?: string | null;
  projectMode?: ProjectMode | null;
  busiType?: string;
  tradeType?: string;
  businessElements: ProjectElement[];
  companyId?: string;
  departmentId?: string;
  staffId?: string;
  accountingGroupId?: string | null;
  customerId?: string | null;
  supplierId?: string | null;
  trusterId?: string | null;
  effectiveDate?: string | null;
  expiryDate?: string | null;
  currency?: string;
  localRate?: number | null;
  report1Currency?: string | null;
  report1Rate?: number | null;
  report2Currency?: string | null;
  report2Rate?: number | null;
  remark?: string;
  changeReason?: string;
  purLines: ProjectLineInput[];
  saleLines: ProjectLineInput[];
}

/** 通用下拉选项。 */
export interface ProjectOption {
  value: string;
  label: string;
}

/** 组织选项（法人组织携带本币快照来源）。 */
export interface ProjectOrganizationOption extends ProjectOption {
  typeCode: string;
  enabled: boolean;
  localCurrency?: string | null;
}

/** 宿主注入的业务项目 API 端口。 */
export interface TradeProjectApi {
  list(projectKind: ProjectKind, filter: ProjectFilter, page: number, pageSize: number): Promise<{ rows: ProjectRow[]; total: number }>;
  detail(id: string): Promise<ProjectDetail>;
  revisions(id: string): Promise<ProjectRow[]>;
  revision(id: string, revisionNo: number): Promise<ProjectRevision>;
  approvals(id: string): Promise<ProjectRow[]>;
  create(draft: ProjectDraftInput, requestId?: string): Promise<{ id: string }>;
  update(id: string, version: number, draft: ProjectDraftInput, requestId?: string): Promise<void>;
  deleteDraft(id: string, version: number): Promise<void>;
  copyPurLines(id: string, version: number, saleCategory: string | null, replaceExisting: boolean, requestId?: string): Promise<{ copiedCount: number }>;
  submit(id: string, version: number, requestId: string): Promise<void>;
  change(id: string, version: number, requestId: string): Promise<{ workingRevisionId: string }>;
  discardChange(id: string, version: number, requestId: string): Promise<void>;
  submitChange(id: string, version: number, requestId: string): Promise<void>;
  terminate(id: string, version: number, terminationDate: string, reason: string, requestId: string): Promise<void>;
  complete(id: string, version: number, requestId: string): Promise<void>;
  reopen(id: string, version: number, requestId: string): Promise<void>;
  references(businessDate: string, keyword?: string): Promise<{ rows: ProjectRow[]; total: number }>;
}

/** 宿主注入的主数据/字典下拉端口。 */
export interface ProjectOptionsApi {
  organizations(): Promise<ProjectOrganizationOption[]>;
  staff(): Promise<ProjectOption[]>;
  partners(): Promise<ProjectOption[]>;
  products(): Promise<ProjectOption[]>;
  units(): Promise<ProjectOption[]>;
  tradeTypes(): Promise<{ value: string; name: string }[]>;
}

/** 宿主注入的对象编码接口。 */
export interface ProjectCodingApi {
  listOptions(): Promise<{ encoderKey: string; name: string }[]>;
  issue(key: string, requestId: string): Promise<{ code: string }>;
}

/** 综合展示状态（主状态 + 审批中/变更中投影）。 */
export function projectStatusKey(row?: ProjectRow | null): string {
  if (!row) return "";
  if (row.approvalState === "SUBMITTED") {
    if (row.pendingAction === "TERMINATION") return "TERMINATING";
    if (row.pendingAction === "CHANGE") return "CHANGE_PENDING";
    return "SUBMITTED";
  }
  if (row.pendingAction === "CHANGE") return "CHANGING";
  return String(row.status ?? "");
}

/** 状态标签色语义。 */
export function projectStatusTone(statusKey: string): "info" | "warning" | "success" | "danger" {
  switch (statusKey) {
    case "EFFECTIVE":
      return "success";
    case "COMPLETED":
      return "info";
    case "SUBMITTED":
    case "CHANGE_PENDING":
    case "CHANGING":
    case "TERMINATING":
      return "warning";
    case "EXPIRED":
    case "TERMINATED":
      return "danger";
    default:
      return "info";
  }
}

/** 按 Q10 精度计算单行含税金额与标准数量预览（最终结果以服务端为准）。 */
export function previewLineAmounts(line: ProjectLineInput): { standardQty: number; taxAmt: number; vatAmt: number } {
  const qty = Number(line.contractQty ?? 0);
  const conv = Number(line.conversionRate ?? 1);
  const price = Number(line.taxPrice ?? 0);
  const vat = Number(line.vatRate ?? 0);
  const taxAmt = round(qty * price, 2);
  const netAmt = vat >= 0 ? round(taxAmt / (1 + vat), 2) : taxAmt;
  return {
    standardQty: round(qty * conv, 6),
    taxAmt,
    vatAmt: round(taxAmt - netAmt, 2)
  };
}

/** 解析后端逗号分隔的 businessElements 字符串。 */
export function parseElements(raw: unknown): ProjectElement[] {
  if (Array.isArray(raw)) {
    return raw.filter((v): v is ProjectElement => typeof v === "string" && (PROJECT_ELEMENTS as readonly string[]).includes(v));
  }
  if (typeof raw !== "string" || !raw.trim()) return [];
  return raw
    .split(",")
    .map(s => s.trim())
    .filter((v): v is ProjectElement => (PROJECT_ELEMENTS as readonly string[]).includes(v));
}

/** 将后端返回的采/销明细行转为无损提交契约。 */
export function toLineInput(row: Record<string, unknown>, isPur: boolean): ProjectLineInput {
  return {
    lineKey: typeof row.lineKey === "string" ? row.lineKey : undefined,
    detailCategory: String(row.detailCategory ?? (isPur ? "PUR110" : "SALE110")),
    linkedSaleLineKey: isPur ? ((row.linkedSaleLineKey as string | null) ?? null) : undefined,
    linkedPurLineKey: !isPur ? ((row.linkedPurLineKey as string | null) ?? null) : undefined,
    productId: row.productId ? String(row.productId) : undefined,
    hsCode: row.hsCode ? String(row.hsCode) : "",
    isSample: Boolean(row.isSample),
    expectDeliveryDate: row.expectDeliveryDate ? String(row.expectDeliveryDate) : null,
    contractQty: Number(row.contractQty ?? 1),
    contractUnitId: row.contractUnitId ? String(row.contractUnitId) : undefined,
    standardUnitId: row.standardUnitId ? String(row.standardUnitId) : undefined,
    conversionRate: Number(row.conversionRate ?? 1),
    taxPrice: Number(row.taxPrice ?? 0),
    vatRate: Number(row.vatRate ?? 0),
    brightCmsRate: row.brightCmsRate != null ? Number(row.brightCmsRate) : null,
    darkCmsRate: row.darkCmsRate != null ? Number(row.darkCmsRate) : null,
    fobAmt: row.fobAmt != null ? Number(row.fobAmt) : null,
    cifAmt: row.cifAmt != null ? Number(row.cifAmt) : null,
    batchNo: row.batchNo ? String(row.batchNo) : "",
    produceDate: row.produceDate ? String(row.produceDate) : null,
    invalidDate: row.invalidDate ? String(row.invalidDate) : null,
    remark: row.remark ? String(row.remark) : ""
  };
}

/** 将当前详情快照转换为完整草稿提交对象，供主表弹窗与明细增删改共用。 */
export function toDraftInput(detail: ProjectDetail, fallbackKind: ProjectKind): ProjectDraftInput {
  const rev = detail.working ?? detail.current;
  const h: Record<string, unknown> = rev?.header ?? {};
  return {
    projectNo: String(detail.header.projectNo ?? ""),
    projectKind: (detail.header.projectKind as ProjectKind) ?? fallbackKind,
    parentProjectId: (h.parentProjectId as string | null) ?? null,
    projectName: String(h.projectName ?? ""),
    projectDate: (h.projectDate as string | null) ?? null,
    projectMode: (h.projectMode as ProjectMode | null) ?? null,
    busiType: String(h.busiType ?? ""),
    tradeType: String(h.tradeType ?? ""),
    businessElements: parseElements(h.businessElements),
    companyId: h.companyId ? String(h.companyId) : undefined,
    departmentId: h.departmentId ? String(h.departmentId) : undefined,
    staffId: h.staffId ? String(h.staffId) : undefined,
    accountingGroupId: (h.accountingGroupId as string | null) ?? null,
    customerId: (h.customerId as string | null) ?? null,
    supplierId: (h.supplierId as string | null) ?? null,
    trusterId: (h.trusterId as string | null) ?? null,
    effectiveDate: (h.effectiveDate as string | null) ?? null,
    expiryDate: (h.expiryDate as string | null) ?? null,
    currency: String(h.currency ?? "CNY"),
    localRate: h.localRate != null ? Number(h.localRate) : 1,
    report1Currency: (h.report1Currency as string | null) ?? null,
    report1Rate: h.report1Rate != null ? Number(h.report1Rate) : null,
    report2Currency: (h.report2Currency as string | null) ?? null,
    report2Rate: h.report2Rate != null ? Number(h.report2Rate) : null,
    remark: String(h.remark ?? ""),
    changeReason: String(h.changeReason ?? ""),
    purLines: (rev?.purLines ?? []).map(row => toLineInput(row, true)),
    saleLines: (rev?.saleLines ?? []).map(row => toLineInput(row, false))
  };
}

function round(value: number, scale: number): number {
  const factor = Math.pow(10, scale);
  return Math.round((value + Number.EPSILON) * factor) / factor;
}
