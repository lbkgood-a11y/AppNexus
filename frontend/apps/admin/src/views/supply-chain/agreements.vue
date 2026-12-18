<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { currentTenant } from "@/utils/tenantContext";
import {
  AppPagination, BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, PageHeader, RecordAuditDetails,
  TabbedDetailTemplate, type ManagementColumn, type RecordAudit
} from "@appnexus/ui";
import { supplyAgreements, type AgreementDetail, type AgreementDraftInput, type AgreementFilter,
  type AgreementRevision, type AgreementRow, type AgreementType } from "@/api/supplyAgreements";
import AgreementEditor from "./AgreementEditor.vue";
import { requestErrorMessage } from "@/utils/http";
import { workflowApi } from "@/api/workflow";
import { agreementStatus, fieldLabels, states, statusTone } from "./agreementPresentation";

defineOptions({ inheritAttrs: false });
const route = useRoute();
const router = useRouter();
const { locale, t } = useI18n();
const lang = computed(() => locale.value.startsWith("zh") ? 0 : 1);
const text = (zh: string, en: string) => lang.value === 0 ? zh : en;
const labels = (value: string) => fieldLabels[value]?.[lang.value] ?? value;
const stateLabel = (value: string) => states[value]?.[lang.value] ?? (value || "—");

const pageTypes = {
  "/supply-chain/purchase-agreements": { type: "PURCHASE", label: ["采购协议", "Purchase agreements"] },
  "/supply-chain/sales-agreements": { type: "SALES", label: ["销售协议", "Sales agreements"] },
  "/supply-chain/tripartite-agreements": { type: "TRIPARTITE", label: ["三方协议", "Tripartite agreements"] }
} as const;
const page = computed(() => pageTypes[route.path as keyof typeof pageTypes]);
const title = computed(() => page.value?.label[lang.value] ?? text("供应链协议", "Supply agreements"));
const selectedId = computed(() => typeof route.query.agreement === "string" ? route.query.agreement : undefined);
const pageHeader = ref<InstanceType<typeof PageHeader>>();

const keyword = ref("");
const statusFilter = ref<string>();
const dates = ref<[string, string]>();
const sort = ref<AgreementFilter["sort"]>("updatedAt");
const result = ref<{ rows: AgreementRow[]; total: number }>();
const currentPage = ref(1);
const pageSize = ref(20);
let applied: AgreementFilter = { sort: "updatedAt" };
let activeType: AgreementType | undefined;
let activeTenant: string | undefined;
let readSequence = 0;
let revisionSequence = 0;
const loading = ref(false);
const error = ref("");
const detail = ref<AgreementDetail>();
const revisions = ref<AgreementRow[]>([]);
const approvals = ref<AgreementRow[]>([]);
const deleteOpen = ref(false);
const deleting = ref(false);
const deleteError = ref("");
const deletedIds = new Set<string>();
const cancelControl = ref<HTMLElement>();
const canEdit = computed(() => Boolean(detail.value?.working)
  && detail.value?.header.approvalState !== "SUBMITTED"
  && (detail.value?.header.status === "DRAFT" || detail.value?.header.pendingAction === "CHANGE"));
const canDelete = computed(() => detail.value?.header.status === "DRAFT"
  && detail.value?.header.approvalState !== "SUBMITTED" && Boolean(detail.value?.working)
  && !detail.value?.current);

/*
 * 生命周期按钮只是对服务端状态机（设计 3.3）的展示投影；最终状态、版本、范围和字段保护均由服务端复核，
 * 页面判断不作为授权依据。同一状态最多一个主按钮：草稿为「提交审批」，变更草稿为「提交变更审批」。
 */
const header = computed(() => detail.value?.header);
const inApproval = computed(() => header.value?.approvalState === "SUBMITTED");
/** 编辑目标为变更草稿。 */
const changing = computed(() => header.value?.pendingAction === "CHANGE");
const canSubmit = computed(() => header.value?.status === "DRAFT" && !inApproval.value
  && header.value?.pendingAction !== "CHANGE" && Boolean(detail.value?.working));
const canSubmitChange = computed(() => changing.value && !inApproval.value);
const canDiscardChange = canSubmitChange;
/** 已到期协议可发起变更续期；已终止不可。 */
const canChange = computed(() => ["EFFECTIVE", "EXPIRED"].includes(header.value?.status ?? "")
  && header.value?.pendingAction === "NONE" && !inApproval.value);
const canTerminate = computed(() => header.value?.status === "EFFECTIVE"
  && header.value?.pendingAction === "NONE" && !inApproval.value);
/** 只有当前轮次发起人能撤回；页面不知道发起人身份，交由工作流服务端判定。 */
const canWithdraw = computed(() => inApproval.value && Boolean(header.value?.approvalInstanceId));

type Command = "submit" | "submitChange" | "change" | "discardChange" | "terminate" | "withdraw";
const commandOpen = ref(false);
const command = ref<Command>("submit");
const commandBusy = ref(false);
const commandError = ref("");
const terminationDate = ref<string>();
const terminationReason = ref("");
const withdrawReason = ref("");
/** 同一次用户命令的幂等键；对话框重开或命令内容变化时重新生成，显式重试复用。 */
let commandAttempt: { signature: string; key: string } | undefined;
const commandTitles: Record<Command, [string, string]> = {
  submit: ["提交审批", "Submit for approval"],
  submitChange: ["提交变更审批", "Submit change for approval"],
  change: ["发起变更", "Start change"],
  discardChange: ["放弃变更", "Discard change"],
  terminate: ["申请终止", "Request termination"],
  withdraw: ["撤回审批", "Withdraw approval"]
};
const commandOperations: Record<Command, string> = {
  submit: "SupplyAgreement.submit", submitChange: "SupplyAgreement.submitChange",
  change: "SupplyAgreement.change", discardChange: "SupplyAgreement.discardChange",
  terminate: "SupplyAgreement.terminate", withdraw: "WorkflowInstance.withdraw"
};
const commandHints: Record<Command, [string, string]> = {
  submit: ["提交后草稿冻结，审批通过即生效；审批中不可修改或删除。",
    "The draft is frozen once submitted and takes effect when approved. It cannot be edited or deleted while in approval."],
  submitChange: ["提交后变更草稿冻结；审批通过后成为新的生效版本，原版本转为历史版本。",
    "The change draft is frozen. Once approved it becomes the new effective revision and the previous one is kept as history."],
  change: ["将以当前生效版本为基础复制出变更草稿，生效版本在变更审批通过前保持不变。",
    "A change draft is copied from the current effective revision, which stays in force until the change is approved."],
  discardChange: ["变更草稿将标记为已放弃，当前生效版本不受影响。",
    "The change draft will be marked as discarded. The current effective revision is not affected."],
  terminate: ["终止审批通过后协议在终止日期后不可再被引用，且不可再变更或续期。",
    "Once approved, the agreement cannot be referenced after the termination date and cannot be changed or renewed."],
  withdraw: ["撤回后回到可编辑状态，可修改后重新提交。",
    "After withdrawal the draft becomes editable again and can be resubmitted."]
};

/** 提交前检查工作修订是否已具备日期、明细及各适用侧 100% 结算比例，便于弹窗直接给出中文字段提示。 */
function submissionIssues(kind: Command): string[] {
  if (kind !== "submit" && kind !== "submitChange") return [];
  const working = detail.value?.working;
  const type = page.value?.type;
  if (!working || !type) return [];
  const missing: string[] = [];
  if (!working.header.effectiveDate) missing.push(labels("effectiveDate"));
  if (!working.header.expiryDate) missing.push(labels("expiryDate"));
  if (!working.header.currency) missing.push(labels("currency"));
  if (kind === "submitChange" && !String(working.header.changeReason ?? "").trim()) {
    missing.push(labels("changeReason"));
  }
  if (!working.lines.length) {
    missing.push(text("商品明细（至少 1 条）", "Product lines (at least 1)"));
  }
  const sides = type === "TRIPARTITE" ? ["PURCHASE", "SALES"] : [type];
  for (const side of sides) {
    const ratioBp = working.settlements
      .filter(row => row.side === side)
      .reduce((sum, row) => sum + Math.round(Number(row.ratio ?? 0) * 10000), 0);
    if (ratioBp !== 10000) {
      missing.push(text(
        `${stateLabel(side)}侧结算方式（比例合计须为 100%）`,
        `${stateLabel(side)} settlements (ratio total must equal 100%)`
      ));
    }
  }
  return missing;
}

function formatSubmissionError(cause: unknown): string {
  const message = requestErrorMessage(cause);
  return message.replace(/\(([a-zA-Z0-9_.\[\]-]+)\)$/, (_, path: string) => {
    const known = fieldLabels[path];
    return known ? `(${text(...known)} / ${path})` : `(${path})`;
  });
}

const commandMissingMessage = computed(() => {
  const missing = submissionIssues(command.value);
  return missing.length
    ? text("当前草稿尚未满足提交条件，请先在「编辑草稿」中补全：" + missing.join("、"),
      "Complete these required items in Edit draft before submitting: " + missing.join(", "))
    : "";
});

function openCommand(kind: Command) {
  command.value = kind;
  commandError.value = "";
  commandAttempt = undefined;
  terminationDate.value = undefined;
  terminationReason.value = "";
  withdrawReason.value = "";
  commandOpen.value = true;
}

/** 只在服务器成功后刷新详情；409 等错误保留在对话框，用户可重新加载后再试。 */
async function runCommand() {
  const row = header.value;
  if (commandBusy.value || !row || row.version === undefined) return;
  const kind = command.value;
  if (commandMissingMessage.value) return;
  if (kind === "terminate" && (!terminationDate.value || !terminationReason.value.trim())) {
    commandError.value = text("请填写终止日期和终止原因", "Enter the termination date and reason");
    return;
  }
  if (kind === "withdraw" && !withdrawReason.value.trim()) {
    commandError.value = text("请填写撤回原因", "Enter the withdrawal reason");
    return;
  }
  const signature = JSON.stringify([kind, row.id, row.version, terminationDate.value, terminationReason.value.trim()]);
  if (commandAttempt?.signature !== signature) commandAttempt = { signature, key: crypto.randomUUID() };
  const key = commandAttempt.key;
  const sequence = readSequence;
  commandBusy.value = true;
  commandError.value = "";
  try {
    switch (kind) {
      case "submit": await supplyAgreements.submit(row.id, row.version, key); break;
      case "submitChange": await supplyAgreements.submitChange(row.id, row.version, key); break;
      case "change": await supplyAgreements.change(row.id, row.version, key); break;
      case "discardChange": await supplyAgreements.discardChange(row.id, row.version, key); break;
      case "terminate":
        await supplyAgreements.terminate(row.id, row.version, terminationDate.value!, terminationReason.value.trim(), key);
        break;
      case "withdraw": await workflowApi.withdraw(String(row.approvalInstanceId), withdrawReason.value.trim()); break;
    }
    if (sequence !== readSequence) return;
    commandOpen.value = false;
    commandAttempt = undefined;
    result.value = undefined;
    ElMessage.success(kind === "withdraw"
      ? text("已提交撤回，审批结果回写后状态更新", "Withdrawal requested; the status updates once the result is delivered")
      : text(commandTitles[kind][0] + "成功", commandTitles[kind][1] + " completed"));
    await loadDetail(row.id);
    if (kind === "change") openEditor();
  } catch (cause) {
    if (sequence === readSequence) commandError.value = formatSubmissionError(cause);
  } finally {
    commandBusy.value = false;
  }
}

const revisionSelection = ref("governing");
const historical = ref<AgreementRevision>();
const revisionLoading = ref(false);
const revisionError = ref("");
const section = ref("lines");
const editing = ref(false);
const saving = ref(false);
const saveError = ref("");
let pendingAttempt: { body: string; key: string } | undefined;
const statuses = ["DRAFT", "EFFECTIVE", "EXPIRED", "TERMINATED"];
const hasPurchase = computed(() => page.value?.type !== "SALES");
const hasSales = computed(() => page.value?.type !== "PURCHASE");

const selectedRevision = computed(() => {
  if (revisionSelection.value === "working") return detail.value?.working;
  if (revisionSelection.value === "governing") return detail.value?.current ?? detail.value?.working;
  return historical.value;
});
const detailHeader = computed(() => selectedRevision.value?.header);
const audit = computed<RecordAudit | undefined>(() => {
  const row = detailHeader.value ?? detail.value?.header;
  if (!row) return undefined;
  const stringOrNull = (value: unknown) => typeof value === "string" ? value : null;
  const stringOrUndefined = (value: unknown) => typeof value === "string" ? value : undefined;
  return {
    createdBy: stringOrNull(row.createdBy), createdByName: stringOrUndefined(row.createdByName),
    createdAt: stringOrNull(row.createdAt),
    updatedBy: stringOrNull(row.updatedBy), updatedByName: stringOrUndefined(row.updatedByName),
    updatedAt: stringOrNull(row.updatedAt)
  };
});

/** 固定列最小宽度由公共表格处理溢出，同一业务字段在窄表和横向滚动中保持列标题。 */
function columns(fields: string[]): ManagementColumn[] {
  return fields.map(key => ({
    key,
    prop: key,
    label: labels(key),
    minWidth: key === "content" ? 320 : key === "updatedAt" || key === "effectiveAt" ? 190 : key === "agreementNo" || key === "counterAgreementNo" ? 180 : 120
  }));
}

const amounts = computed(() => [
  ...(hasPurchase.value ? ["purchaseAmount"] : []), ...(hasSales.value ? ["salesAmount"] : [])
]);
const listColumns = computed<ManagementColumn[]>(() => [
  ...columns(["status", "agreementNo", "counterAgreementNo", "counterpartyName", "effectiveDate", "expiryDate",
    "currency", ...amounts.value.filter(key => result.value?.rows.some(row => Object.hasOwn(row, key))),
    "revisionNo", "updatedAt"])
]);
const revisionFields = computed(() => [
  "counterAgreementNo", "counterpartyName", ...(hasPurchase.value ? ["supplierName"] : []),
  ...(hasSales.value ? ["customerName"] : []), "companyName", "departmentName", "staffName", "accountingGroupName",
  "agreementNatureName", "tradeTypeName", "signingTypeName", "signingDate", "signingPlace", "bidNo",
  "effectiveDate", "expiryDate", "currency", "localCurrency", "localRate", "report1Currency", "report1Rate",
  "report2Currency", "report2Rate", ...amounts.value, "commissionCurrency", "commissionBasisName",
  "commissionRate", "commissionPartyName", "changeReason", "remark"
].filter(key => {
  if (!detailHeader.value) return false;
  if (Object.hasOwn(detailHeader.value, key)) return true;
  const sourceKey: Record<string, string> = {
    companyName: "companyId", departmentName: "departmentId", staffName: "staffId",
    accountingGroupName: "accountingGroupId", agreementNatureName: "agreementNature",
    tradeTypeName: "tradeType", signingTypeName: "signingType", commissionBasisName: "commissionBasis"
  };
  return Boolean(sourceKey[key] && Object.hasOwn(detailHeader.value, sourceKey[key]));
}));
const lineColumns = computed(() => columns(["productName", "unitName", "quantity",
  ...(page.value?.type === "TRIPARTITE" ? ["customerName"] : []),
  ...(hasPurchase.value ? ["purchaseUnitPrice", "purchaseTaxRate"] : []),
  ...(hasSales.value ? ["salesUnitPrice", "salesTaxRate"] : []), "remark"]));
const settlementColumns = computed(() => columns(["side", "timingName", "paymentMethodName", "dueDateBasisName", "termDays",
  "expectedDate", "ratio", ...["amount", "localAmount", "report1Amount", "report2Amount"]
    .filter(key => selectedRevision.value?.settlements.some(row => Object.hasOwn(row, key))), "remark"]));
const termColumns = computed(() => columns(["termLevel", "termNo", "title", "content"]));
const approvalColumns = computed(() => columns(["roundNo", "purpose", "result", "submittedAt", "completedAt"]));
const versionColumns = computed(() => columns(["revisionNo", "revisionStatus", "effectiveAt", "changeReason"]));

/** 装饰真实服务器展示字段，日期按业务日原值显示。缺少授权名称时使用统一占位。 */
function display(row: AgreementRow | undefined, key: string): string {
  const value = row?.[key];
  if (value === null || value === undefined || value === "") return "—";
  return String(value);
}

function timestamp(value: unknown): string {
  if (!value) return "—";
  const date = new Date(String(value));
  return Number.isNaN(date.getTime()) ? "—" : new Intl.DateTimeFormat(locale.value,
    { dateStyle: "medium", timeStyle: "medium" }).format(date);
}

/** 丢弃失效查询响应，切换菜单或详情不会让上一页数据进入当前展示。 */
async function loadList(target = currentPage.value, capacity = pageSize.value) {
  const type = page.value?.type;
  if (!type || selectedId.value) return;
  const sequence = ++readSequence;
  loading.value = true;
  error.value = "";
  try {
    let data = await supplyAgreements.list(type, applied, target, capacity);
    if (sequence !== readSequence) return;
    const resolved = Math.max(1, Math.min(target, Math.ceil(data.total / capacity)));
    if (resolved !== target) data = await supplyAgreements.list(type, applied, resolved, capacity);
    if (sequence !== readSequence) return;
    result.value = data;
    currentPage.value = resolved;
    pageSize.value = capacity;
  } catch (cause) {
    if (sequence === readSequence) {
      result.value = undefined;
      error.value = requestErrorMessage(cause);
    }
  } finally {
    if (sequence === readSequence) loading.value = false;
  }
}

function search() {
  applied = { keyword: keyword.value || undefined, status: statusFilter.value || undefined,
    effectiveFrom: dates.value?.[0], effectiveTo: dates.value?.[1], sort: sort.value };
  void loadList(1);
}

function resetQuery() {
  keyword.value = "";
  statusFilter.value = undefined;
  dates.value = undefined;
  sort.value = "updatedAt";
  search();
}

function showAgreement(id: string) {
  void router.push({ path: route.path, query: { agreement: id } });
}

function backToList() {
  void router.push({ path: route.path });
}

/** 打开当前菜单的草稿表单，并在渲染后将键盘焦点移至页头返回按钮。 */
function openEditor() {
  saveError.value = "";
  pendingAttempt = undefined;
  editing.value = true;
  void nextTick(() => pageHeader.value?.focusBack());
}

function cancelEdit() {
  editing.value = false;
  saveError.value = "";
  pendingAttempt = undefined;
}

function numberOrNull(value: unknown) {
  if (value === null || value === undefined || value === "") return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/** 从已读取的工作修订还原编辑契约；金额列只读展示，不回填到输入。 */
function editableDraft(): AgreementDraftInput | undefined {
  const revision = detail.value?.working ?? detail.value?.current;
  if (!revision) return undefined;
  const header = revision.header;
  const text = (key: string) => typeof header[key] === "string" ? header[key] as string : undefined;
  return {
    agreementNo: detail.value?.header.agreementNo, agreementType: page.value?.type,
    counterAgreementNo: text("counterAgreementNo"), agreementNature: text("agreementNature"),
    tradeType: text("tradeType"), signingType: text("signingType"),
    companyId: text("companyId"), departmentId: text("departmentId"), staffId: text("staffId"),
    accountingGroupId: text("accountingGroupId"),
    counterpartyId: text("counterpartyId"), supplierId: text("supplierId"), customerId: text("customerId"),
    signingDate: text("signingDate") ?? null, signingPlace: text("signingPlace"), bidNo: text("bidNo"),
    effectiveDate: text("effectiveDate") ?? null, expiryDate: text("expiryDate") ?? null,
    currency: text("currency"), localRate: numberOrNull(header.localRate),
    report1Rate: numberOrNull(header.report1Rate), report2Rate: numberOrNull(header.report2Rate),
    commissionCurrency: text("commissionCurrency"), commissionBasis: text("commissionBasis"),
    commissionRate: numberOrNull(header.commissionRate), commissionPartyId: text("commissionPartyId"),
    remark: text("remark"),
    changeReason: changing.value ? text("changeReason") : undefined,
    lines: revision.lines.map(line => ({
      lineKey: String(line.lineKey ?? ""), productId: String(line.productId ?? ""),
      unitId: String(line.unitId ?? ""), quantity: line.quantity as number | undefined,
      customerId: line.inheritsCustomer ? "" : String(line.customerId ?? ""),
      purchaseUnitPrice: numberOrNull(line.purchaseUnitPrice) ?? undefined,
      purchaseTaxRate: numberOrNull(line.purchaseTaxRate) ?? undefined,
      salesUnitPrice: numberOrNull(line.salesUnitPrice) ?? undefined,
      salesTaxRate: numberOrNull(line.salesTaxRate) ?? undefined,
      remark: String(line.remark ?? "")
    })),
    settlements: revision.settlements.map(row => ({
      side: String(row.side ?? ""), timing: String(row.timing ?? ""),
      paymentMethod: String(row.paymentMethod ?? ""), dueDateBasis: String(row.dueDateBasis ?? ""),
      termDays: (row.termDays as number | null) ?? null,
      expectedDate: (row.expectedDate as string | null) ?? null,
      ratio: numberOrNull(row.ratio) ?? undefined, remark: String(row.remark ?? "")
    })),
    terms: revision.terms.map(row => ({
      termLevel: Number(row.termLevel ?? 1), termNo: String(row.termNo ?? ""),
      title: String(row.title ?? ""), content: String(row.content ?? "")
    }))
  };
}

const editorInitial = computed(editableDraft);

/** 内容未变时保留同一幂等键，网络失败后的显式重试不会重复创建。 */
async function saveDraft(draft: AgreementDraftInput) {
  if (saving.value || !page.value) return;
  const body = JSON.stringify(draft);
  if (pendingAttempt?.body !== body) pendingAttempt = { body, key: crypto.randomUUID() };
  saving.value = true;
  saveError.value = "";
  try {
    const id = selectedId.value;
    if (id) {
      await supplyAgreements.update(id, detail.value?.header.version ?? 0, draft, pendingAttempt.key);
      ElMessage.success(text("草稿已保存", "Draft saved"));
      editing.value = false;
      await loadDetail(id);
    } else {
      const created = await supplyAgreements.create(draft, pendingAttempt.key);
      ElMessage.success(text("草稿已创建", "Draft created"));
      editing.value = false;
      result.value = undefined;
      await router.replace({ path: route.path, query: { agreement: created.id } });
    }
    pendingAttempt = undefined;
  } catch (cause) {
    saveError.value = requestErrorMessage(cause);
  } finally {
    saving.value = false;
  }
}

/** 每次弹出显示当前草稿，先聚焦取消按钮，避免键盘默认动作直接提交删除。 */
function confirmDelete() {
  deleteError.value = "";
  deleteOpen.value = true;
}

function focusCancel() {
  cancelControl.value?.querySelector("button")?.focus();
}

/** 仅在服务器成功后离开详情，发送原读取版本以防覆盖并发审批或编辑。 */
async function deleteDraft() {
  const row = detail.value?.header;
  if (deleting.value || !canDelete.value || !row || row.version === undefined) return;
  const sequence = readSequence;
  deleting.value = true;
  deleteError.value = "";
  try {
    await supplyAgreements.deleteDraft(row.id, row.version);
    if (sequence !== readSequence) return;
    // 记录已删除标识，防止路由退回列表过程中任何异步重读再次查询已删除记录触发 403。
    deletedIds.add(row.id);
    readSequence++;
    detail.value = undefined;
    revisions.value = [];
    approvals.value = [];
    deleteOpen.value = false;
    result.value = undefined;
    ElMessage.success(text("草稿已删除", "Draft deleted"));
    await router.replace({ path: route.path });
  } catch (cause) {
    if (sequence === readSequence) deleteError.value = requestErrorMessage(cause);
  } finally {
    deleting.value = false;
  }
}

/** 详情、历史和审批分别由相同的服务端读取操作授权。 */
async function loadDetail(id: string) {
  if (deletedIds.has(id)) return;
  const sequence = ++readSequence;
  loading.value = true;
  error.value = "";
  try {
    const head = await supplyAgreements.detail(id);
    if (sequence !== readSequence) return;
    if (head.header.agreementType !== page.value?.type) {
      error.value = text("此协议在当前页面不可用", "This agreement is unavailable on this page");
      return;
    }
    const [versions, rounds] = await Promise.all([supplyAgreements.revisions(id), supplyAgreements.approvals(id)]);
    if (sequence !== readSequence) return;
    detail.value = head;
    revisions.value = versions;
    approvals.value = rounds;
  } catch (cause) {
    if (sequence === readSequence) {
      result.value = undefined;
      error.value = requestErrorMessage(cause);
    }
  } finally {
    if (sequence === readSequence) loading.value = false;
  }
}

async function chooseRevision(choice: string) {
  revisionSelection.value = choice;
  historical.value = undefined;
  revisionError.value = "";
  const sequence = ++revisionSequence;
  const id = selectedId.value;
  revisionLoading.value = Boolean(id && /^\d+$/.test(choice));
  if (!id || !revisionLoading.value) return;
  try {
    const selected = await supplyAgreements.revision(id, Number(choice));
    if (sequence === revisionSequence) historical.value = selected;
  } catch (cause) {
    if (sequence === revisionSequence) revisionError.value = requestErrorMessage(cause);
  } finally {
    if (sequence === revisionSequence) revisionLoading.value = false;
  }
}

watch(() => [page.value?.type, selectedId.value, currentTenant.value?.tenantId] as const, ([type, id, tenant]) => {
  readSequence++;
  revisionSequence++;
  cancelEdit();
  detail.value = undefined;
  revisions.value = [];
  approvals.value = [];
  revisionSelection.value = "governing";
  historical.value = undefined;
  revisionLoading.value = false;
  revisionError.value = "";
  section.value = "lines";
  deleteOpen.value = false;
  deleteError.value = "";
  commandOpen.value = false;
  commandError.value = "";
  error.value = "";
  loading.value = false;
  if (activeType !== type || activeTenant !== tenant) {
    activeType = type;
    activeTenant = tenant;
    result.value = undefined;
    currentPage.value = 1;
    if (!id) { resetQuery(); return; }
  }
  if (id && !deletedIds.has(id)) {
    void nextTick(() => pageHeader.value?.focusBack());
    void loadDetail(id);
  } else {
    void loadList();
  }
}, { immediate: true });
</script>

<template>
  <BusinessWorkspace v-if="!selectedId && !editing" v-bind="$attrs" :title="title">
    <template #search>
      <el-form inline @submit.prevent="search">
        <el-form-item :label="text('协议编号或对方协议号', 'Agreement or counterparty no.')">
          <el-input v-model.trim="keyword" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="labels('status')">
          <el-select v-model="statusFilter" clearable style="width: 150px">
            <el-option v-for="value in statuses" :key="value" :value="value" :label="stateLabel(value)" />
          </el-select>
        </el-form-item>
        <el-form-item :label="labels('effectiveDate')">
          <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD"
            :start-placeholder="text('起始日期', 'Start date')" :end-placeholder="text('结束日期', 'End date')" />
        </el-form-item>
        <el-form-item :label="text('排序', 'Sort by')">
          <el-select v-model="sort" style="width: 150px">
            <el-option v-for="key in ['updatedAt', 'agreementNo', 'effectiveDate']" :key="key"
              :value="key" :label="labels(key)" />
          </el-select>
        </el-form-item>
        <el-form-item class="management-filter-actions">
          <el-button v-operation="'SupplyAgreement.list'" type="primary" native-type="submit" :loading="loading">
            {{ t("masterData.search") }}
          </el-button>
          <el-button v-operation="'SupplyAgreement.list'" :disabled="loading" @click="resetQuery">
            {{ t("masterData.reset") }}
          </el-button>
        </el-form-item>
      </el-form>
    </template>
    <template #data>
      <FloatingError :title="error" />
      <ManagementTable embedded heading-level="h2" :title="title" :rows="result?.rows ?? []" :total="result?.total"
        :columns="listColumns" :loading="loading" :excel-export="false" :paginate-locally="false"
        row-key="id"
        :empty-text="error ? text('查询失败', 'Unable to load agreements') : t('masterData.empty')"
        @refresh="loadList()">
        <template #actions>
          <el-button v-operation="'SupplyAgreement.create'" type="primary" @click="openEditor">
            {{ text("新建协议", "New agreement") }}
          </el-button>
        </template>
        <template #status="{ row }">
          <el-tag class="app-status-tag" :type="statusTone(agreementStatus(row))">{{ stateLabel(agreementStatus(row)) }}</el-tag>
        </template>
        <template #agreementNo="{ row }">
          <el-button v-operation="'SupplyAgreement.list'" link type="primary" @click="showAgreement(row.id)">
            {{ row.agreementNo }}
          </el-button>
        </template>
        <template #counterpartyName="{ row }">{{ display(row, 'counterpartyName') }}</template>
        <template #revisionNo="{ row }">{{ row.revisionNo || "—" }}</template>
        <template #updatedAt="{ row }">{{ timestamp(row.updatedAt) }}</template>
        <template #pagination>
          <AppPagination :current-page="currentPage" :page-size="pageSize" :total="result?.total ?? 0"
            :disabled="loading" layout="total, sizes, prev, pager, next, jumper"
            @update:current-page="value => loadList(value)" @update:page-size="size => loadList(1, size)" />
        </template>
      </ManagementTable>
    </template>
  </BusinessWorkspace>

  <AgreementEditor v-else-if="editing" v-bind="$attrs" :type="page?.type ?? 'PURCHASE'" :id="selectedId"
    :initial="editorInitial"
    :saved-local-currency="(detail?.working?.header?.localCurrency ?? detail?.current?.header?.localCurrency) as string | undefined"
    :changing="Boolean(selectedId) && changing" :saving="saving" :error="saveError"
    @save="saveDraft">
    <template #header="{ submit, termOpen }">
      <PageHeader ref="pageHeader" :title="selectedId ? (changing ? text('编辑变更草稿', 'Edit change draft') : text('编辑协议草稿', 'Edit agreement draft')) : text('新建协议', 'New agreement')"
        :breadcrumbs="[title, selectedId ? text('编辑草稿', 'Edit draft') : text('新建', 'New')]"
        :back-label="text('返回', 'Back')" :back-disabled="saving" @back="cancelEdit">
        <template #meta v-if="detail">
          <el-tag effect="plain">{{ detail.header.agreementNo }}</el-tag>
          <el-tag class="app-status-tag" :type="statusTone(agreementStatus(detail.header))">
            {{ stateLabel(agreementStatus(detail.header)) }}
          </el-tag>
        </template>
        <template #actions>
          <el-button :disabled="saving || termOpen" @click="cancelEdit">{{ text('取消', 'Cancel') }}</el-button>
          <el-button v-if="!selectedId" v-operation="'SupplyAgreement.create'" type="primary" :loading="saving"
            :disabled="termOpen" @click="submit">{{ text('保存草稿', 'Save draft') }}</el-button>
          <el-button v-else v-operation="'SupplyAgreement.update'" type="primary" :loading="saving"
            :disabled="termOpen" @click="submit">{{ text('保存草稿', 'Save draft') }}</el-button>
        </template>
      </PageHeader>
    </template>
    <template v-if="audit" #system><RecordAuditDetails :audit="audit" /></template>
  </AgreementEditor>

  <TabbedDetailTemplate v-else v-bind="$attrs" master-data system-last>
    <template #header>
      <PageHeader ref="pageHeader" :title="detail?.header.agreementNo ?? title"
        :breadcrumbs="[title, text('协议详情', 'Agreement details')]" :back-label="text('返回列表', 'Back to list')"
        :back-disabled="deleting" @back="backToList">
        <template v-if="detail" #meta>
          <el-tag class="app-status-tag" :type="statusTone(agreementStatus(detail.header))">
            {{ stateLabel(agreementStatus(detail.header)) }}
          </el-tag>
        </template>
        <template v-if="detail" #actions>
          <el-button v-if="canDelete" v-operation="'SupplyAgreement.delete'" type="danger" plain
            :disabled="deleting" @click="confirmDelete">{{ text("删除草稿", "Delete draft") }}</el-button>
          <el-button v-if="canWithdraw" v-operation="'WorkflowInstance.withdraw'" type="warning" plain
            @click="openCommand('withdraw')">{{ text("撤回审批", "Withdraw approval") }}</el-button>
          <el-button v-if="canDiscardChange" v-operation="'SupplyAgreement.discardChange'" type="danger" plain
            @click="openCommand('discardChange')">{{ text("放弃变更", "Discard change") }}</el-button>
          <el-button v-if="canTerminate" v-operation="'SupplyAgreement.terminate'" type="danger" plain
            @click="openCommand('terminate')">{{ text("申请终止", "Request termination") }}</el-button>
          <el-button v-if="canEdit" v-operation="'SupplyAgreement.update'" @click="openEditor">
            {{ changing ? text("编辑变更草稿", "Edit change draft") : text("编辑草稿", "Edit draft") }}
          </el-button>
          <el-button v-if="canChange" v-operation="'SupplyAgreement.change'" type="primary"
            @click="openCommand('change')">
            {{ header?.status === "EXPIRED" ? text("变更续期", "Change to renew") : text("发起变更", "Start change") }}
          </el-button>
          <el-button v-if="canSubmit" v-operation="'SupplyAgreement.submit'" type="primary"
            @click="openCommand('submit')">{{ text("提交审批", "Submit for approval") }}</el-button>
          <el-button v-if="canSubmitChange" v-operation="'SupplyAgreement.submitChange'" type="primary"
            @click="openCommand('submitChange')">{{ text("提交变更审批", "Submit change for approval") }}</el-button>
        </template>
      </PageHeader>
      <ManagedDialog v-model="commandOpen" :title="text(...commandTitles[command])" :busy="commandBusy"
        :maximizable="false" :draggable="false" :resizable="false" :close-on-click-modal="false">
        <p>{{ detail?.header.agreementNo }} · {{ text(...commandHints[command]) }}</p>
        <el-form class="business-border-label-form" label-position="top" @submit.prevent="runCommand">
          <template v-if="command === 'terminate'">
            <el-form-item :label="labels('terminationDate')" required>
              <el-date-picker v-model="terminationDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="labels('terminationReason')" required>
              <el-input v-model="terminationReason" type="textarea" :rows="3" maxlength="500" show-word-limit />
            </el-form-item>
          </template>
          <el-form-item v-if="command === 'withdraw'" :label="text('撤回原因', 'Withdrawal reason')" required>
            <el-input v-model="withdrawReason" type="textarea" :rows="3" maxlength="500" show-word-limit />
          </el-form-item>
        </el-form>
        <el-alert v-if="commandMissingMessage" type="warning" :closable="false" show-icon
          :title="commandMissingMessage" style="margin-bottom: 12px" />
        <FloatingError :title="commandError" />
        <template #footer>
          <el-button v-operation="commandOperations[command]" :disabled="commandBusy" @click="commandOpen = false">
            {{ text("取消", "Cancel") }}
          </el-button>
          <el-button v-operation="commandOperations[command]"
            :type="['terminate', 'discardChange'].includes(command) ? 'danger' : 'primary'"
            :disabled="Boolean(commandMissingMessage)"
            :loading="commandBusy" @click="runCommand">{{ text(...commandTitles[command]) }}</el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog v-model="deleteOpen" :title="text('删除草稿', 'Delete draft')"
        :busy="deleting" :maximizable="false" :draggable="false" :resizable="false"
        :close-on-click-modal="false" @opened="focusCancel">
        <p>{{ detail?.header.agreementNo }} · {{ text("删除后无法恢复。", "This action cannot be undone.") }}</p>
        <FloatingError :title="deleteError" />
        <template #footer>
          <span ref="cancelControl">
            <el-button v-operation="'SupplyAgreement.delete'" :disabled="deleting" @click="deleteOpen = false">
              {{ text("取消", "Cancel") }}
            </el-button>
          </span>
          <el-button v-operation="'SupplyAgreement.delete'" type="danger" :loading="deleting" @click="deleteDraft">
            {{ text("删除草稿", "Delete draft") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>
    <template #summary>
      <FloatingError :title="error" />
      <el-skeleton :loading="loading" animated>
        <template #default>
          <el-form v-if="detail" label-position="top">
            <el-form-item :label="labels('revisionNo')">
              <el-select :model-value="revisionSelection" @update:model-value="chooseRevision">
                <el-option value="governing" :label="detail.current ? text('当前生效版本', 'Current effective version') : text('工作版本', 'Working version')" />
                <el-option v-if="detail.current && detail.working" value="working" :label="text('工作版本', 'Working version')" />
                <el-option v-for="row in revisions" :key="row.id" :value="String(row.revisionNo)"
                  :label="text('版本 ', 'Revision ') + row.revisionNo" />
              </el-select>
            </el-form-item>
            <FloatingError :title="revisionError" />
            <div v-loading="revisionLoading" class="detail-field-grid">
              <el-form-item v-for="key in revisionFields" :key="key" :label="labels(key)">
                <span>{{ display(detailHeader, key) }}</span>
              </el-form-item>
              <el-form-item v-if="detail.header.terminationDate" :label="labels('terminationDate')">
                {{ display(detail.header, "terminationDate") }}
              </el-form-item>
              <el-form-item v-if="detail.header.terminationReason" :label="labels('terminationReason')">
                {{ display(detail.header, "terminationReason") }}
              </el-form-item>
            </div>
          </el-form>
        </template>
      </el-skeleton>
    </template>
    <template v-if="detail" #tabs>
      <el-tabs v-model="section">
        <el-tab-pane :label="text('商品明细', 'Product lines')" name="lines" lazy>
          <ManagementTable readonly-view embedded heading-level="h2" :title="text('商品明细', 'Product lines')"
            :rows="selectedRevision?.lines ?? []" :columns="lineColumns" :loading="revisionLoading"
            :excel-export="false" :refreshable="false" row-key="id">
            <template #productName="{ row }">{{ display(row, 'productName') }}</template>
            <template #unitName="{ row }">{{ display(row, 'unitName') }}</template>
            <template #customerName="{ row }">{{ display(row, 'customerName') }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="text('结算方式', 'Settlements')" name="settlements" lazy>
          <ManagementTable readonly-view embedded heading-level="h2" :title="text('结算方式', 'Settlements')"
            :rows="selectedRevision?.settlements ?? []" :columns="settlementColumns" :loading="revisionLoading"
            :excel-export="false" :refreshable="false" row-key="id">
            <template #side="{ row }">{{ stateLabel(String(row.side ?? "")) }}</template>
            <template #timingName="{ row }">{{ display(row, 'timingName') }}</template>
            <template #paymentMethodName="{ row }">{{ display(row, 'paymentMethodName') }}</template>
            <template #dueDateBasisName="{ row }">{{ display(row, 'dueDateBasisName') }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="text('协议条款', 'Terms')" name="terms" lazy>
          <ManagementTable readonly-view embedded heading-level="h2" :title="text('协议条款', 'Terms')"
            :rows="selectedRevision?.terms ?? []" :columns="termColumns" :loading="revisionLoading"
            :excel-export="false" :refreshable="false" row-key="id" />
        </el-tab-pane>
        <el-tab-pane :label="text('版本历史', 'Revision history')" name="revisions" lazy>
          <ManagementTable readonly-view embedded heading-level="h2" :title="text('版本历史', 'Revision history')"
            :rows="revisions" :columns="versionColumns" :excel-export="false" :refreshable="false" row-key="id">
            <template #revisionNo="{ row }">
              <el-button v-operation="'SupplyAgreement.list'" type="primary" link :loading="revisionLoading"
                @click="chooseRevision(String(row.revisionNo)); section = 'lines'">{{ row.revisionNo }}</el-button>
            </template>
            <template #revisionStatus="{ row }">{{ stateLabel(String(row.revisionStatus ?? "")) }}</template>
            <template #effectiveAt="{ row }">{{ timestamp(row.effectiveAt) }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="text('审批历史', 'Approval history')" name="approvals" lazy>
          <ManagementTable readonly-view embedded heading-level="h2" :title="text('审批历史', 'Approval history')"
            :rows="approvals" :columns="approvalColumns" :excel-export="false" :refreshable="false" row-key="id">
            <template #purpose="{ row }">{{ stateLabel(String(row.purpose ?? "")) }}</template>
            <template #result="{ row }">{{ stateLabel(String(row.result ?? "SUBMITTED")) }}</template>
            <template #submittedAt="{ row }">{{ timestamp(row.submittedAt) }}</template>
            <template #completedAt="{ row }">{{ timestamp(row.completedAt) }}</template>
          </ManagementTable>
        </el-tab-pane>
      </el-tabs>
    </template>
    <template v-if="audit" #system><RecordAuditDetails :audit="audit" /></template>
  </TabbedDetailTemplate>
</template>
