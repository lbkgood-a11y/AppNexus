import type { AgreementRow } from "@/api/supplyAgreements";

type Label = readonly [string, string];

/** 业务状态译名用于列表和详情，相同状态在两处保持一致。 */
export const states: Record<string, Label> = {
  DRAFT: ["草稿", "Draft"], EFFECTIVE: ["已生效", "Effective"], EXPIRED: ["已到期", "Expired"],
  TERMINATED: ["已终止", "Terminated"], SUBMITTED: ["审批中", "In approval"],
  CHANGE_DRAFT: ["变更草稿", "Change draft"], CHANGE_SUBMITTED: ["变更审批中", "Change in approval"],
  TERMINATION_SUBMITTED: ["终止审批中", "Termination in approval"], REJECTED: ["已驳回", "Rejected"],
  WITHDRAWN: ["已撤回", "Withdrawn"], APPROVED: ["已通过", "Approved"],
  SUPERSEDED: ["已封存", "Superseded"], DISCARDED: ["已放弃", "Discarded"],
  CREATE: ["新建", "Creation"], CHANGE: ["变更", "Change"], TERMINATION: ["终止", "Termination"],
  PURCHASE: ["采购", "Purchase"], SALES: ["销售", "Sales"]
};

/** 与编辑契约共享的基础字段、明细和审计标签。 */
export const fieldLabels: Record<string, Label> = {
  status: ["状态", "Status"], agreementNo: ["协议编号", "Agreement no."],
  counterAgreementNo: ["对方协议号", "Counterparty no."], counterpartyName: ["协议方", "Counterparty"],
  companyId: ["法人组织", "Legal entity"], companyName: ["法人组织", "Legal entity"],
  departmentId: ["业务部门", "Department"], departmentName: ["业务部门", "Department"],
  staffId: ["业务员", "Staff member"], staffName: ["业务员", "Staff member"],
  accountingGroupId: ["核算组", "Accounting group"], accountingGroupName: ["核算组", "Accounting group"],
  supplierName: ["供应商", "Supplier"], customerName: ["客户", "Customer"],
  currency: ["原币", "Currency"], localCurrency: ["本币", "Local currency"], localRate: ["本币汇率", "Local rate"],
  report1Currency: ["报告币一", "Reporting currency 1"], report2Currency: ["报告币二", "Reporting currency 2"],
  report1Rate: ["报告币一汇率", "Reporting rate 1"], report2Rate: ["报告币二汇率", "Reporting rate 2"],
  effectiveDate: ["生效日期", "Effective date"], expiryDate: ["失效日期", "Expiry date"],
  signingDate: ["签约日期", "Signing date"], signingPlace: ["签约地点", "Signing location"],
  agreementNature: ["协议性质", "Agreement nature"], agreementNatureName: ["协议性质", "Agreement nature"],
  tradeType: ["贸易类型", "Trade type"], tradeTypeName: ["贸易类型", "Trade type"],
  signingType: ["签约类型", "Signing type"], signingTypeName: ["签约类型", "Signing type"],
  bidNo: ["中标编号", "Bid no."],
  purchaseAmount: ["采购金额", "Purchase amount"], salesAmount: ["销售金额", "Sales amount"],
  commissionCurrency: ["付佣币种", "Commission currency"],
  commissionBasis: ["付佣依据", "Commission basis"], commissionBasisName: ["付佣依据", "Commission basis"],
  commissionRate: ["佣金比例", "Commission rate"], commissionPartyName: ["付佣客户", "Commission customer"],
  revisionNo: ["版本", "Revision"], revisionStatus: ["修订状态", "Revision status"],
  effectiveAt: ["版本生效时间", "Revision effective at"], changeReason: ["变更原因", "Change reason"],
  terminationDate: ["终止日期", "Termination date"], terminationReason: ["终止原因", "Termination reason"],
  productName: ["商品", "Product"], unitName: ["单位", "Unit"], quantity: ["数量", "Quantity"],
  purchaseUnitPrice: ["采购含税单价", "Purchase unit price"], purchaseTaxRate: ["采购税率", "Purchase tax rate"],
  salesUnitPrice: ["销售含税单价", "Sales unit price"], salesTaxRate: ["销售税率", "Sales tax rate"],
  side: ["侧别", "Side"], timing: ["结算时点", "Timing"], timingName: ["结算时点", "Timing"],
  paymentMethod: ["付款方式", "Payment method"], paymentMethodName: ["付款方式", "Payment method"],
  dueDateBasis: ["到期依据", "Due date basis"], dueDateBasisName: ["到期依据", "Due date basis"],
  termDays: ["账期天数", "Term days"],
  expectedDate: ["预计结算日期", "Expected date"], ratio: ["结算比例", "Ratio"],
  amount: ["结算金额", "Settlement amount"], localAmount: ["本币金额", "Local amount"],
  report1Amount: ["报告币一金额", "Reporting amount 1"], report2Amount: ["报告币二金额", "Reporting amount 2"],
  termLevel: ["层级", "Level"], termNo: ["条款编号", "Term no."], title: ["标题", "Title"],
  content: ["条款正文", "Content"], remark: ["备注", "Notes"], roundNo: ["轮次", "Round"],
  purpose: ["审批用途", "Purpose"], result: ["审批结果", "Result"],
  submittedAt: ["提交时间", "Submitted at"], completedAt: ["完成时间", "Completed at"],
  updatedAt: ["修改时间", "Updated at"], operations: ["操作", "Actions"]
};

/** 从正交状态推导页面状态，不改写服务端状态用于后续命令。 */
export function agreementStatus(row: AgreementRow): string {
  if (row.pendingAction === "CHANGE") return row.approvalState === "SUBMITTED" ? "CHANGE_SUBMITTED" : "CHANGE_DRAFT";
  if (row.pendingAction === "TERMINATION" && row.approvalState === "SUBMITTED") return "TERMINATION_SUBMITTED";
  if (row.status === "DRAFT" && row.approvalState) return row.approvalState;
  return row.status ?? "";
}

/** 沿用已有状态标签的语义颜色。 */
export function statusTone(code: string): "success" | "danger" | "warning" | "info" {
  if (["EFFECTIVE", "APPROVED"].includes(code)) return "success";
  if (["TERMINATED", "REJECTED"].includes(code)) return "danger";
  if (["SUBMITTED", "CHANGE_DRAFT", "CHANGE_SUBMITTED", "TERMINATION_SUBMITTED"].includes(code)) return "warning";
  return "info";
}
