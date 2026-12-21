<script setup lang="ts">
import { computed, nextTick, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import type { AccountingGroupApi } from "@appnexus/master-data/accounting-group";
import {
  AppPagination, BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, PageHeader, RecordAuditDetails,
  TabbedDetailTemplate, type ManagementColumn, type RecordAudit
} from "@appnexus/ui";
import AgreementEditor from "./AgreementEditor.vue";
import {
  agreementStatus,
  statusTone,
  type AgreementCodingApi,
  type AgreementDetail,
  type AgreementDraftInput,
  type AgreementFilter,
  type AgreementOptionsApi,
  type AgreementRevision,
  type AgreementRow,
  type AgreementType,
  type SupplyAgreementApi
} from "./index";

defineOptions({ inheritAttrs: false });

const props = defineProps<{
  /** 宿主注入的供应链协议 API 客户端。 */
  api: SupplyAgreementApi;
  /** 宿主注入的引用主数据与业务字典查询端口。 */
  optionsApi: AgreementOptionsApi;
  /** 宿主注入的对象编码候选与发号端口。 */
  codingApi: AgreementCodingApi;
  /** 宿主注入的核算组查询与部门默认核算组端口。 */
  accountingGroupApi: AccountingGroupApi;
  /** 宿主注入的工作流撤回命令，复用统一审批撤回接口。 */
  withdraw: (instanceId: string, reason: string) => Promise<unknown>;
  /** 当前会话租户标识，变化时重置列表与详情状态。 */
  tenantId?: string;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();

const route = useRoute();
const router = useRouter();
const { locale, t, te } = useI18n();

const labels = (value: string) => {
  const key = "supplyAgreement.fields." + value;
  return te(key) ? t(key) : value;
};
const stateLabel = (value: string) => {
  if (!value) return "—";
  const key = "supplyAgreement.states." + value;
  return te(key) ? t(key) : value;
};

const pageTypes = {
  "/supply-chain/purchase-agreements": { type: "PURCHASE", titleKey: "supplyAgreement.pages.purchase" },
  "/supply-chain/sales-agreements": { type: "SALES", titleKey: "supplyAgreement.pages.sales" },
  "/supply-chain/tripartite-agreements": { type: "TRIPARTITE", titleKey: "supplyAgreement.pages.tripartite" }
} as const;
const page = computed(() => pageTypes[route.path as keyof typeof pageTypes]);
const title = computed(() => (page.value ? t(page.value.titleKey) : t("supplyAgreement.pages.default")));
const selectedId = computed(() => (typeof route.query.agreement === "string" ? route.query.agreement : undefined));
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
 * 生命周期按钮只是对服务端状态机的展示投影；最终状态、版本、范围和字段保护均由服务端复核，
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

const commandOperations: Record<Command, string> = {
  submit: "SupplyAgreement.submit", submitChange: "SupplyAgreement.submitChange",
  change: "SupplyAgreement.change", discardChange: "SupplyAgreement.discardChange",
  terminate: "SupplyAgreement.terminate", withdraw: "WorkflowInstance.withdraw"
};

/** 提交前检查工作修订是否已具备日期、明细及各适用侧 100% 结算比例，便于弹窗直接给出本地化字段提示。 */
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
    missing.push(t("supplyAgreement.validation.submitMissingLines"));
  }
  const sides = type === "TRIPARTITE" ? ["PURCHASE", "SALES"] : [type];
  for (const side of sides) {
    const ratioBp = working.settlements
      .filter(row => row.side === side)
      .reduce((sum, row) => sum + Math.round(Number(row.ratio ?? 0) * 10000), 0);
    if (ratioBp !== 10000) {
      missing.push(t("supplyAgreement.validation.submitMissingSettlements", { side: stateLabel(side) }));
    }
  }
  return missing;
}

/** 将服务端返回的字段路径后缀补充为本地化字段名，便于用户定位缺失或错误项。 */
function formatSubmissionError(cause: unknown): string {
  const message = props.errorText(cause);
  return message.replace(/\(([a-zA-Z0-9_.\[\]-]+)\)$/, (_, path: string) => {
    const key = "supplyAgreement.fields." + path;
    return te(key) ? `(${t(key)} / ${path})` : `(${path})`;
  });
}

const commandMissingMessage = computed(() => {
  const missing = submissionIssues(command.value);
  return missing.length
    ? t("supplyAgreement.validation.submitMissing", {
        items: missing.join(t("supplyAgreement.validation.listSeparator"))
      })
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
    commandError.value = t("supplyAgreement.validation.terminationRequired");
    return;
  }
  if (kind === "withdraw" && !withdrawReason.value.trim()) {
    commandError.value = t("supplyAgreement.validation.withdrawalReasonRequired");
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
      case "submit": await props.api.submit(row.id, row.version, key); break;
      case "submitChange": await props.api.submitChange(row.id, row.version, key); break;
      case "change": await props.api.change(row.id, row.version, key); break;
      case "discardChange": await props.api.discardChange(row.id, row.version, key); break;
      case "terminate":
        await props.api.terminate(row.id, row.version, terminationDate.value!, terminationReason.value.trim(), key);
        break;
      case "withdraw": await props.withdraw(String(row.approvalInstanceId), withdrawReason.value.trim()); break;
    }
    if (sequence !== readSequence) return;
    commandOpen.value = false;
    commandAttempt = undefined;
    result.value = undefined;
    ElMessage.success(t("supplyAgreement.commandSuccess." + kind));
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
  const stringOrNull = (value: unknown) => (typeof value === "string" ? value : null);
  const stringOrUndefined = (value: unknown) => (typeof value === "string" ? value : undefined);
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
    let data = await props.api.list(type, applied, target, capacity);
    if (sequence !== readSequence) return;
    const resolved = Math.max(1, Math.min(target, Math.ceil(data.total / capacity)));
    if (resolved !== target) data = await props.api.list(type, applied, resolved, capacity);
    if (sequence !== readSequence) return;
    result.value = data;
    currentPage.value = resolved;
    pageSize.value = capacity;
  } catch (cause) {
    if (sequence === readSequence) {
      result.value = undefined;
      error.value = props.errorText(cause);
    }
  } finally {
    if (sequence === readSequence) loading.value = false;
  }
}

function search() {
  applied = {
    keyword: keyword.value || undefined, status: statusFilter.value || undefined,
    effectiveFrom: dates.value?.[0], effectiveTo: dates.value?.[1], sort: sort.value
  };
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
  const revisionHeader = revision.header;
  const textValue = (key: string) => (typeof revisionHeader[key] === "string" ? revisionHeader[key] as string : undefined);
  return {
    agreementNo: detail.value?.header.agreementNo, agreementType: page.value?.type,
    counterAgreementNo: textValue("counterAgreementNo"), agreementNature: textValue("agreementNature"),
    tradeType: textValue("tradeType"), signingType: textValue("signingType"),
    companyId: textValue("companyId"), departmentId: textValue("departmentId"), staffId: textValue("staffId"),
    accountingGroupId: textValue("accountingGroupId"),
    counterpartyId: textValue("counterpartyId"), supplierId: textValue("supplierId"), customerId: textValue("customerId"),
    signingDate: textValue("signingDate") ?? null, signingPlace: textValue("signingPlace"), bidNo: textValue("bidNo"),
    effectiveDate: textValue("effectiveDate") ?? null, expiryDate: textValue("expiryDate") ?? null,
    currency: textValue("currency"), localRate: numberOrNull(revisionHeader.localRate),
    report1Rate: numberOrNull(revisionHeader.report1Rate), report2Rate: numberOrNull(revisionHeader.report2Rate),
    commissionCurrency: textValue("commissionCurrency"), commissionBasis: textValue("commissionBasis"),
    commissionRate: numberOrNull(revisionHeader.commissionRate), commissionPartyId: textValue("commissionPartyId"),
    remark: textValue("remark"),
    changeReason: changing.value ? textValue("changeReason") : undefined,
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
      await props.api.update(id, detail.value?.header.version ?? 0, draft, pendingAttempt.key);
      ElMessage.success(t("supplyAgreement.messages.draftSaved"));
      editing.value = false;
      await loadDetail(id);
    } else {
      const created = await props.api.create(draft, pendingAttempt.key);
      ElMessage.success(t("supplyAgreement.messages.draftCreated"));
      editing.value = false;
      result.value = undefined;
      await router.replace({ path: route.path, query: { agreement: created.id } });
    }
    pendingAttempt = undefined;
  } catch (cause) {
    saveError.value = props.errorText(cause);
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
    await props.api.deleteDraft(row.id, row.version);
    if (sequence !== readSequence) return;
    // 记录已删除标识，防止路由退回列表过程中任何异步重读再次查询已删除记录触发 403。
    deletedIds.add(row.id);
    readSequence++;
    detail.value = undefined;
    revisions.value = [];
    approvals.value = [];
    deleteOpen.value = false;
    result.value = undefined;
    ElMessage.success(t("supplyAgreement.messages.draftDeleted"));
    await router.replace({ path: route.path });
  } catch (cause) {
    if (sequence === readSequence) deleteError.value = props.errorText(cause);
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
    const head = await props.api.detail(id);
    if (sequence !== readSequence) return;
    if (head.header.agreementType !== page.value?.type) {
      error.value = t("supplyAgreement.messages.unavailableOnPage");
      return;
    }
    const [versions, rounds] = await Promise.all([props.api.revisions(id), props.api.approvals(id)]);
    if (sequence !== readSequence) return;
    detail.value = head;
    revisions.value = versions;
    approvals.value = rounds;
  } catch (cause) {
    if (sequence === readSequence) {
      result.value = undefined;
      error.value = props.errorText(cause);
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
    const selected = await props.api.revision(id, Number(choice));
    if (sequence === revisionSequence) historical.value = selected;
  } catch (cause) {
    if (sequence === revisionSequence) revisionError.value = props.errorText(cause);
  } finally {
    if (sequence === revisionSequence) revisionLoading.value = false;
  }
}

watch(() => [page.value?.type, selectedId.value, props.tenantId] as const, ([type, id, tenant]) => {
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
        <el-form-item :label="t('supplyAgreement.filters.keyword')">
          <el-input v-model.trim="keyword" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="labels('status')">
          <el-select v-model="statusFilter" clearable style="width: 150px">
            <el-option v-for="value in statuses" :key="value" :value="value" :label="stateLabel(value)" />
          </el-select>
        </el-form-item>
        <el-form-item :label="labels('effectiveDate')">
          <el-date-picker
            v-model="dates"
            type="daterange"
            value-format="YYYY-MM-DD"
            :start-placeholder="t('supplyAgreement.placeholders.startDate')"
            :end-placeholder="t('supplyAgreement.placeholders.endDate')"
          />
        </el-form-item>
        <el-form-item :label="t('supplyAgreement.filters.sortBy')">
          <el-select v-model="sort" style="width: 150px">
            <el-option
              v-for="key in ['updatedAt', 'agreementNo', 'effectiveDate']"
              :key="key"
              :value="key"
              :label="labels(key)"
            />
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
      <ManagementTable
        embedded
        heading-level="h2"
        :title="title"
        :rows="result?.rows ?? []"
        :total="result?.total"
        :columns="listColumns"
        :loading="loading"
        :excel-export="false"
        :paginate-locally="false"
        row-key="id"
        :empty-text="error ? t('supplyAgreement.messages.loadFailed') : t('masterData.empty')"
        @refresh="loadList()"
      >
        <template #actions>
          <el-button v-operation="'SupplyAgreement.create'" type="primary" @click="openEditor">
            {{ t("supplyAgreement.actions.newAgreement") }}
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
        <template #counterpartyName="{ row }">{{ display(row, "counterpartyName") }}</template>
        <template #revisionNo="{ row }">{{ row.revisionNo || "—" }}</template>
        <template #updatedAt="{ row }">{{ timestamp(row.updatedAt) }}</template>
        <template #pagination>
          <AppPagination
            :current-page="currentPage"
            :page-size="pageSize"
            :total="result?.total ?? 0"
            :disabled="loading"
            layout="total, sizes, prev, pager, next, jumper"
            @update:current-page="value => loadList(value)"
            @update:page-size="size => loadList(1, size)"
          />
        </template>
      </ManagementTable>
    </template>
  </BusinessWorkspace>

  <AgreementEditor
    v-else-if="editing"
    v-bind="$attrs"
    :type="page?.type ?? 'PURCHASE'"
    :id="selectedId"
    :initial="editorInitial"
    :saved-local-currency="(detail?.working?.header?.localCurrency ?? detail?.current?.header?.localCurrency) as string | undefined"
    :changing="Boolean(selectedId) && changing"
    :saving="saving"
    :error="saveError"
    :options-api="optionsApi"
    :coding-api="codingApi"
    :accounting-group-api="accountingGroupApi"
    :error-text="errorText"
    @save="saveDraft"
  >
    <template #header="{ submit, termOpen }">
      <PageHeader
        ref="pageHeader"
        :title="selectedId
          ? (changing ? t('supplyAgreement.headers.editChangeDraft') : t('supplyAgreement.headers.editDraft'))
          : t('supplyAgreement.headers.newAgreement')"
        :breadcrumbs="[title, selectedId ? t('supplyAgreement.breadcrumbs.editDraft') : t('supplyAgreement.breadcrumbs.new')]"
        :back-label="t('supplyAgreement.actions.back')"
        :back-disabled="saving"
        @back="cancelEdit"
      >
        <template v-if="detail" #meta>
          <el-tag effect="plain">{{ detail.header.agreementNo }}</el-tag>
          <el-tag class="app-status-tag" :type="statusTone(agreementStatus(detail.header))">
            {{ stateLabel(agreementStatus(detail.header)) }}
          </el-tag>
        </template>
        <template #actions>
          <el-button :disabled="saving || termOpen" @click="cancelEdit">{{ t("supplyAgreement.actions.cancel") }}</el-button>
          <el-button
            v-if="!selectedId"
            v-operation="'SupplyAgreement.create'"
            type="primary"
            :loading="saving"
            :disabled="termOpen"
            @click="submit"
          >
            {{ t("supplyAgreement.actions.saveDraft") }}
          </el-button>
          <el-button
            v-else
            v-operation="'SupplyAgreement.update'"
            type="primary"
            :loading="saving"
            :disabled="termOpen"
            @click="submit"
          >
            {{ t("supplyAgreement.actions.saveDraft") }}
          </el-button>
        </template>
      </PageHeader>
    </template>
    <template v-if="audit" #system><RecordAuditDetails :audit="audit" /></template>
  </AgreementEditor>

  <TabbedDetailTemplate v-else v-bind="$attrs" master-data system-last>
    <template #header>
      <PageHeader
        ref="pageHeader"
        :title="detail?.header.agreementNo ?? title"
        :breadcrumbs="[title, t('supplyAgreement.breadcrumbs.detail')]"
        :back-label="t('supplyAgreement.actions.backToList')"
        :back-disabled="deleting"
        @back="backToList"
      >
        <template v-if="detail" #meta>
          <el-tag class="app-status-tag" :type="statusTone(agreementStatus(detail.header))">
            {{ stateLabel(agreementStatus(detail.header)) }}
          </el-tag>
        </template>
        <template v-if="detail" #actions>
          <el-button
            v-if="canDelete"
            v-operation="'SupplyAgreement.delete'"
            type="danger"
            plain
            :disabled="deleting"
            @click="confirmDelete"
          >
            {{ t("supplyAgreement.actions.deleteDraft") }}
          </el-button>
          <el-button
            v-if="canWithdraw"
            v-operation="'WorkflowInstance.withdraw'"
            type="warning"
            plain
            @click="openCommand('withdraw')"
          >
            {{ t("supplyAgreement.commands.withdraw") }}
          </el-button>
          <el-button
            v-if="canDiscardChange"
            v-operation="'SupplyAgreement.discardChange'"
            type="danger"
            plain
            @click="openCommand('discardChange')"
          >
            {{ t("supplyAgreement.commands.discardChange") }}
          </el-button>
          <el-button
            v-if="canTerminate"
            v-operation="'SupplyAgreement.terminate'"
            type="danger"
            plain
            @click="openCommand('terminate')"
          >
            {{ t("supplyAgreement.commands.terminate") }}
          </el-button>
          <el-button v-if="canEdit" v-operation="'SupplyAgreement.update'" @click="openEditor">
            {{ changing ? t("supplyAgreement.actions.editChangeDraft") : t("supplyAgreement.actions.editDraft") }}
          </el-button>
          <el-button v-if="canChange" v-operation="'SupplyAgreement.change'" type="primary" @click="openCommand('change')">
            {{ header?.status === "EXPIRED" ? t("supplyAgreement.actions.changeToRenew") : t("supplyAgreement.commands.change") }}
          </el-button>
          <el-button v-if="canSubmit" v-operation="'SupplyAgreement.submit'" type="primary" @click="openCommand('submit')">
            {{ t("supplyAgreement.commands.submit") }}
          </el-button>
          <el-button
            v-if="canSubmitChange"
            v-operation="'SupplyAgreement.submitChange'"
            type="primary"
            @click="openCommand('submitChange')"
          >
            {{ t("supplyAgreement.commands.submitChange") }}
          </el-button>
        </template>
      </PageHeader>
      <ManagedDialog
        v-model="commandOpen"
        :title="t('supplyAgreement.commands.' + command)"
        :busy="commandBusy"
        :maximizable="false"
        :draggable="false"
        :resizable="false"
        :close-on-click-modal="false"
      >
        <p>{{ detail?.header.agreementNo }} · {{ t("supplyAgreement.commandHints." + command) }}</p>
        <el-form class="business-border-label-form" label-position="top" @submit.prevent="runCommand">
          <template v-if="command === 'terminate'">
            <el-form-item :label="labels('terminationDate')" required>
              <el-date-picker v-model="terminationDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="labels('terminationReason')" required>
              <el-input v-model="terminationReason" type="textarea" :rows="3" maxlength="500" show-word-limit />
            </el-form-item>
          </template>
          <el-form-item v-if="command === 'withdraw'" :label="t('supplyAgreement.fields.withdrawalReason')" required>
            <el-input v-model="withdrawReason" type="textarea" :rows="3" maxlength="500" show-word-limit />
          </el-form-item>
        </el-form>
        <el-alert
          v-if="commandMissingMessage"
          type="warning"
          :closable="false"
          show-icon
          :title="commandMissingMessage"
          style="margin-bottom: 12px"
        />
        <FloatingError :title="commandError" />
        <template #footer>
          <el-button v-operation="commandOperations[command]" :disabled="commandBusy" @click="commandOpen = false">
            {{ t("supplyAgreement.actions.cancel") }}
          </el-button>
          <el-button
            v-operation="commandOperations[command]"
            :type="['terminate', 'discardChange'].includes(command) ? 'danger' : 'primary'"
            :disabled="Boolean(commandMissingMessage)"
            :loading="commandBusy"
            @click="runCommand"
          >
            {{ t("supplyAgreement.commands." + command) }}
          </el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog
        v-model="deleteOpen"
        :title="t('supplyAgreement.actions.deleteDraft')"
        :busy="deleting"
        :maximizable="false"
        :draggable="false"
        :resizable="false"
        :close-on-click-modal="false"
        @opened="focusCancel"
      >
        <p>{{ detail?.header.agreementNo }} · {{ t("supplyAgreement.messages.deleteIrreversible") }}</p>
        <FloatingError :title="deleteError" />
        <template #footer>
          <span ref="cancelControl">
            <el-button v-operation="'SupplyAgreement.delete'" :disabled="deleting" @click="deleteOpen = false">
              {{ t("supplyAgreement.actions.cancel") }}
            </el-button>
          </span>
          <el-button v-operation="'SupplyAgreement.delete'" type="danger" :loading="deleting" @click="deleteDraft">
            {{ t("supplyAgreement.actions.deleteDraft") }}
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
                <el-option
                  value="governing"
                  :label="detail.current ? t('supplyAgreement.revisions.currentEffective') : t('supplyAgreement.revisions.working')"
                />
                <el-option v-if="detail.current && detail.working" value="working" :label="t('supplyAgreement.revisions.working')" />
                <el-option
                  v-for="row in revisions"
                  :key="row.id"
                  :value="String(row.revisionNo)"
                  :label="t('supplyAgreement.revisions.numbered', { no: row.revisionNo })"
                />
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
        <el-tab-pane :label="t('supplyAgreement.tabs.lines')" name="lines" lazy>
          <ManagementTable
            readonly-view
            embedded
            heading-level="h2"
            :title="t('supplyAgreement.tabs.lines')"
            :rows="selectedRevision?.lines ?? []"
            :columns="lineColumns"
            :loading="revisionLoading"
            :excel-export="false"
            :refreshable="false"
            row-key="id"
          >
            <template #productName="{ row }">{{ display(row, "productName") }}</template>
            <template #unitName="{ row }">{{ display(row, "unitName") }}</template>
            <template #customerName="{ row }">{{ display(row, "customerName") }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.settlements')" name="settlements" lazy>
          <ManagementTable
            readonly-view
            embedded
            heading-level="h2"
            :title="t('supplyAgreement.tabs.settlements')"
            :rows="selectedRevision?.settlements ?? []"
            :columns="settlementColumns"
            :loading="revisionLoading"
            :excel-export="false"
            :refreshable="false"
            row-key="id"
          >
            <template #side="{ row }">{{ stateLabel(String(row.side ?? "")) }}</template>
            <template #timingName="{ row }">{{ display(row, "timingName") }}</template>
            <template #paymentMethodName="{ row }">{{ display(row, "paymentMethodName") }}</template>
            <template #dueDateBasisName="{ row }">{{ display(row, "dueDateBasisName") }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.terms')" name="terms" lazy>
          <ManagementTable
            readonly-view
            embedded
            heading-level="h2"
            :title="t('supplyAgreement.tabs.terms')"
            :rows="selectedRevision?.terms ?? []"
            :columns="termColumns"
            :loading="revisionLoading"
            :excel-export="false"
            :refreshable="false"
            row-key="id"
          />
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.revisions')" name="revisions" lazy>
          <ManagementTable
            readonly-view
            embedded
            heading-level="h2"
            :title="t('supplyAgreement.tabs.revisions')"
            :rows="revisions"
            :columns="versionColumns"
            :excel-export="false"
            :refreshable="false"
            row-key="id"
          >
            <template #revisionNo="{ row }">
              <el-button
                v-operation="'SupplyAgreement.list'"
                type="primary"
                link
                :loading="revisionLoading"
                @click="chooseRevision(String(row.revisionNo)); section = 'lines'"
              >
                {{ row.revisionNo }}
              </el-button>
            </template>
            <template #revisionStatus="{ row }">{{ stateLabel(String(row.revisionStatus ?? "")) }}</template>
            <template #effectiveAt="{ row }">{{ timestamp(row.effectiveAt) }}</template>
          </ManagementTable>
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.approvals')" name="approvals" lazy>
          <ManagementTable
            readonly-view
            embedded
            heading-level="h2"
            :title="t('supplyAgreement.tabs.approvals')"
            :rows="approvals"
            :columns="approvalColumns"
            :excel-export="false"
            :refreshable="false"
            row-key="id"
          >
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
