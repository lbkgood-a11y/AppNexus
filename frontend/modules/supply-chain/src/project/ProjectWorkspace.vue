<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import {
  AppPagination,
  BusinessWorkspace,
  FloatingError,
  ManagedDialog,
  ManagementTable,
  PageHeader,
  RecordAuditDetails,
  TabbedDetailTemplate,
  VxeColumn,
  VxeTable,
  type ManagementColumn,
  type RecordAudit
} from "@appnexus/ui";
import ProjectEditor from "./ProjectEditor.vue";
import ProjectLineDialog from "./ProjectLineDialog.vue";
import {
  parseElements,
  projectStatusKey,
  projectStatusTone,
  toDraftInput,
  toLineInput,
  type ProjectDetail,
  type ProjectFilter,
  type ProjectKind,
  type ProjectLineInput,
  type ProjectOptionsApi,
  type ProjectRow,
  type TradeProjectApi
} from "./index";

defineOptions({ inheritAttrs: false });

/** 供应链业务项目工作台：列表复用 BusinessWorkspace + ManagementTable，详情遵循客商样板 TabbedDetailTemplate。 */
const props = defineProps<{
  /** 宿主注入的业务项目接口端口。 */
  api: TradeProjectApi;
  /** 宿主注入的主数据与字典选项端口。 */
  optionsApi: ProjectOptionsApi;
  /** 宿主注入的统一审批撤回方法。 */
  withdraw: (instanceId: string, reason: string) => Promise<unknown>;
  /** 当前租户标识，切换时重新查询列表。 */
  tenantId?: string;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();

const route = useRoute();
const router = useRouter();
const { t, te } = useI18n();

const pageKinds: Record<string, { kind: ProjectKind; titleKey: string }> = {
  "/supply-chain/projects-sale-for-buy": { kind: "SALE_FOR_BUY", titleKey: "tradeProject.pages.saleForBuy" },
  "/supply-chain/projects-buy-for-sale": { kind: "BUY_FOR_SALE", titleKey: "tradeProject.pages.buyForSale" }
};
const activePage = computed<{ kind: ProjectKind; titleKey: string }>(
  () => pageKinds[route.path] ?? { kind: "SALE_FOR_BUY", titleKey: "tradeProject.pages.default" }
);
const title = computed(() => t(activePage.value.titleKey));
const selectedId = computed(() => (typeof route.query.project === "string" ? route.query.project : undefined));

const keyword = ref("");
const statusFilter = ref<string>();
const sort = ref<ProjectFilter["sort"]>("updatedAt");
const currentPage = ref(1);
const pageSize = ref(20);
const loading = ref(false);
const error = ref("");
const result = ref<{ rows: ProjectRow[]; total: number }>({ rows: [], total: 0 });

const detail = ref<ProjectDetail | null>(null);
const revisions = ref<ProjectRow[]>([]);
const approvals = ref<ProjectRow[]>([]);
const activeTab = ref("purLines");
const editorOpen = ref(false);
const editorDetail = ref<ProjectDetail | null>(null);

const terminateOpen = ref(false);
const terminateFormRef = ref<FormInstance>();
const terminateForm = reactive({ date: "", reason: "" });
const terminateError = ref("");
const commandBusy = ref(false);
const deleteOpen = ref(false);
const deleteError = ref("");
const deleteCancelRef = ref<HTMLElement>();

const lineDialogOpen = ref(false);
const lineSide = ref<"pur" | "sale">("pur");
const lineIndex = ref(-1);
const lineInitial = ref<ProjectLineInput | null>(null);
const lineError = ref("");
const removeLineOpen = ref(false);
const removeLineTarget = ref<{ side: "pur" | "sale"; index: number } | null>(null);
const removeLineError = ref("");
const removeLineCancelRef = ref<HTMLElement>();

const terminateRules = computed<FormRules>(() => ({
  date: [{ required: true, message: t("tradeProject.validation.terminationDateRequired"), trigger: "change" }],
  reason: [{ required: true, whitespace: true, message: t("tradeProject.validation.terminationReasonRequired"), trigger: "blur" }]
}));

/** 按前端规范：业务状态作为第一数据列，项目编号紧随其后；金额/数量列右对齐。 */
const columns = computed<ManagementColumn[]>(() => [
  { key: "status", prop: "status", label: t("tradeProject.fields.status"), minWidth: 120 },
  { key: "projectNo", prop: "projectNo", label: t("tradeProject.fields.projectNo"), minWidth: 160 },
  { key: "projectName", prop: "projectName", label: t("tradeProject.fields.projectName"), minWidth: 180 },
  { key: "currency", prop: "currency", label: t("tradeProject.fields.currency"), minWidth: 90 },
  { key: "purchaseAmount", prop: "purchaseAmount", label: t("tradeProject.fields.purchaseAmount"), minWidth: 130, align: "right" },
  { key: "salesAmount", prop: "salesAmount", label: t("tradeProject.fields.salesAmount"), minWidth: 130, align: "right" },
  { key: "companyName", prop: "companyName", label: t("tradeProject.fields.companyId"), minWidth: 150 },
  { key: "staffName", prop: "staffName", label: t("tradeProject.fields.staffId"), minWidth: 110 }
]);

const header = computed(() => detail.value?.header);
const activeRevision = computed(() => detail.value?.working ?? detail.value?.current ?? null);
const inApproval = computed(() => header.value?.approvalState === "SUBMITTED");
const canEdit = computed(() => Boolean(detail.value?.working) && !inApproval.value
  && (header.value?.status === "DRAFT" || header.value?.pendingAction === "CHANGE"));
const canDelete = computed(() => header.value?.status === "DRAFT" && !inApproval.value && !detail.value?.current);
const canSubmit = computed(() => header.value?.status === "DRAFT" && !inApproval.value
  && header.value?.pendingAction !== "CHANGE" && Boolean(detail.value?.working));
const canChange = computed(() => ["EFFECTIVE", "EXPIRED"].includes(String(header.value?.status ?? ""))
  && header.value?.pendingAction === "NONE" && !inApproval.value);
const canDiscardChange = computed(() => header.value?.pendingAction === "CHANGE" && !inApproval.value);
const canSubmitChange = canDiscardChange;
const canTerminate = computed(() => header.value?.status === "EFFECTIVE"
  && header.value?.pendingAction === "NONE" && !inApproval.value);
const canComplete = canTerminate;
const canReopen = computed(() => header.value?.status === "COMPLETED" && !inApproval.value);
const canWithdraw = computed(() => inApproval.value && Boolean(header.value?.approvalInstanceId));
const canCopyPur = computed(() => canEdit.value && Boolean(activeRevision.value?.purLines.length));

const audit = computed<RecordAudit | null>(() => {
  if (!header.value) return null;
  return {
    createdBy: (header.value.createdBy as string | null) ?? null,
    createdByName: (header.value.createdByName as string | null) ?? null,
    createdAt: (header.value.createdAt as string | null) ?? null,
    updatedBy: (header.value.updatedBy as string | null) ?? null,
    updatedByName: (header.value.updatedByName as string | null) ?? null,
    updatedAt: (header.value.updatedAt as string | null) ?? null
  };
});

/** 空值占位统一显示 “—”，0 不视为空值。 */
const cellText = (value: unknown) => (value === null || value === undefined || value === "" ? "—" : String(value));
const enumText = (prefix: string, value: unknown) => {
  if (!value) return "—";
  const key = `${prefix}.${String(value)}`;
  return te(key) ? t(key) : String(value);
};
const rowStatusKey = (row: object) => projectStatusKey(row as ProjectRow);
const rowStatusTone = (row: object) => projectStatusTone(projectStatusKey(row as ProjectRow));
const asRow = (row: object) => row as ProjectRow;

async function loadList(page = currentPage.value, size = pageSize.value) {
  currentPage.value = page;
  pageSize.value = size;
  loading.value = true;
  error.value = "";
  try {
    result.value = await props.api.list(
      activePage.value.kind,
      { keyword: keyword.value || undefined, status: statusFilter.value || undefined, sort: sort.value },
      currentPage.value,
      pageSize.value
    );
  } catch (err) {
    error.value = props.errorText(err);
  } finally {
    loading.value = false;
  }
}

function resetFilters() {
  keyword.value = "";
  statusFilter.value = undefined;
  sort.value = "updatedAt";
  void loadList(1, pageSize.value);
}

async function loadDetail(id: string) {
  error.value = "";
  try {
    detail.value = await props.api.detail(id);
  } catch (err) {
    error.value = props.errorText(err);
    return;
  }
  const [revsRes, appsRes] = await Promise.allSettled([
    props.api.revisions(id),
    props.api.approvals(id)
  ]);
  revisions.value = revsRes.status === "fulfilled" ? revsRes.value : [];
  approvals.value = appsRes.status === "fulfilled" ? appsRes.value : [];
  const subFailure = [revsRes, appsRes].find(r => r.status === "rejected");
  if (subFailure && subFailure.status === "rejected") {
    error.value = props.errorText(subFailure.reason);
  }
}

function openRow(id: string) {
  router.replace({ path: route.path, query: { ...route.query, project: id } });
}

function closeDetail() {
  const query = { ...route.query };
  delete query.project;
  router.replace({ path: route.path, query });
}

function openCreate() {
  editorDetail.value = null;
  editorOpen.value = true;
}

function openEdit() {
  editorDetail.value = detail.value;
  editorOpen.value = true;
}

function openTerminate() {
  terminateForm.date = "";
  terminateForm.reason = "";
  terminateError.value = "";
  terminateOpen.value = true;
}

function openDelete() {
  deleteError.value = "";
  deleteOpen.value = true;
}

function focusDeleteCancel() {
  deleteCancelRef.value?.querySelector("button")?.focus();
}

function openAddLine(side: "pur" | "sale") {
  lineSide.value = side;
  lineIndex.value = -1;
  lineInitial.value = null;
  lineError.value = "";
  lineDialogOpen.value = true;
}

function openEditLine(side: "pur" | "sale", row: Record<string, unknown>, index: number) {
  lineSide.value = side;
  lineIndex.value = index;
  lineInitial.value = toLineInput(row, side === "pur");
  lineError.value = "";
  lineDialogOpen.value = true;
}

async function saveLine(line: ProjectLineInput) {
  if (!detail.value || !selectedId.value || commandBusy.value) return;
  commandBusy.value = true;
  lineError.value = "";
  try {
    const payload = toDraftInput(detail.value, activePage.value.kind);
    const list = lineSide.value === "pur" ? [...payload.purLines] : [...payload.saleLines];
    if (lineIndex.value >= 0) list[lineIndex.value] = line;
    else list.push(line);
    if (lineSide.value === "pur") payload.purLines = list;
    else payload.saleLines = list;
    await props.api.update(selectedId.value, version(), payload);
    lineDialogOpen.value = false;
    ElMessage.success(t("tradeProject.messages.lineSaved"));
    await loadDetail(selectedId.value);
    void loadList();
  } catch (err) {
    lineError.value = props.errorText(err);
  } finally {
    commandBusy.value = false;
  }
}

function openRemoveLine(side: "pur" | "sale", index: number) {
  removeLineTarget.value = { side, index };
  removeLineError.value = "";
  removeLineOpen.value = true;
}

function focusRemoveLineCancel() {
  removeLineCancelRef.value?.querySelector("button")?.focus();
}

async function confirmRemoveLine() {
  if (!detail.value || !selectedId.value || !removeLineTarget.value || commandBusy.value) return;
  const { side, index } = removeLineTarget.value;
  commandBusy.value = true;
  removeLineError.value = "";
  try {
    const payload = toDraftInput(detail.value, activePage.value.kind);
    if (side === "pur") payload.purLines = payload.purLines.filter((_, i) => i !== index);
    else payload.saleLines = payload.saleLines.filter((_, i) => i !== index);
    await props.api.update(selectedId.value, version(), payload);
    removeLineOpen.value = false;
    removeLineTarget.value = null;
    ElMessage.success(t("tradeProject.messages.lineRemoved"));
    await loadDetail(selectedId.value);
    void loadList();
  } catch (err) {
    removeLineError.value = props.errorText(err);
  } finally {
    commandBusy.value = false;
  }
}

const elementLabels = (raw: unknown) => {
  const list = parseElements(raw);
  return list.length ? list.map(code => t("tradeProject.elements." + code)).join("、") : "—";
};

async function runAction(action: () => Promise<unknown>, successKey: string, refreshList = true) {
  commandBusy.value = true;
  error.value = "";
  try {
    await action();
    ElMessage.success(t(successKey));
    if (selectedId.value) await loadDetail(selectedId.value);
    if (refreshList) await loadList();
  } catch (err) {
    error.value = props.errorText(err);
  } finally {
    commandBusy.value = false;
  }
}

const version = () => Number(header.value?.version ?? 0);

function doSubmit() {
  if (!selectedId.value) return;
  runAction(() => props.api.submit(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.submitted");
}
function doChange() {
  if (!selectedId.value) return;
  runAction(() => props.api.change(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.changeStarted");
}
function doDiscardChange() {
  if (!selectedId.value) return;
  runAction(() => props.api.discardChange(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.changeDiscarded");
}
function doSubmitChange() {
  if (!selectedId.value) return;
  runAction(() => props.api.submitChange(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.submitted");
}
function doComplete() {
  if (!selectedId.value) return;
  runAction(() => props.api.complete(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.completed");
}
function doReopen() {
  if (!selectedId.value) return;
  runAction(() => props.api.reopen(selectedId.value!, version(), crypto.randomUUID()), "tradeProject.messages.reopened");
}
function doCopyPurLines() {
  if (!selectedId.value) return;
  runAction(() => props.api.copyPurLines(selectedId.value!, version(), null, false), "tradeProject.messages.copied");
}
function doWithdraw() {
  const inst = header.value?.approvalInstanceId;
  if (!inst) return;
  runAction(() => props.withdraw(String(inst), t("tradeProject.messages.withdrawReason")), "tradeProject.messages.withdrawn");
}
async function doTerminate() {
  if (commandBusy.value || !selectedId.value) return;
  const valid = await terminateFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  commandBusy.value = true;
  terminateError.value = "";
  try {
    await props.api.terminate(
      selectedId.value,
      version(),
      terminateForm.date,
      terminateForm.reason.trim(),
      crypto.randomUUID()
    );
    terminateOpen.value = false;
    ElMessage.success(t("tradeProject.messages.submitted"));
    await loadDetail(selectedId.value);
    await loadList();
  } catch (err) {
    terminateError.value = props.errorText(err);
  } finally {
    commandBusy.value = false;
  }
}
async function confirmDelete() {
  if (commandBusy.value || !selectedId.value) return;
  commandBusy.value = true;
  deleteError.value = "";
  try {
    await props.api.deleteDraft(selectedId.value, version());
    deleteOpen.value = false;
    closeDetail();
    ElMessage.success(t("tradeProject.messages.deleted"));
    await loadList();
  } catch (err) {
    deleteError.value = props.errorText(err);
  } finally {
    commandBusy.value = false;
  }
}

async function onSaved(id: string) {
  if (route.query.project === id) {
    await loadDetail(id);
  } else {
    await router.replace({ path: route.path, query: { ...route.query, project: id } });
  }
  void loadList();
}

watch(
  [() => route.path, () => props.tenantId],
  () => {
    detail.value = null;
    loadList(1, pageSize.value);
  },
  { immediate: true }
);

watch(
  selectedId,
  id => {
    if (id) loadDetail(id);
    else detail.value = null;
  },
  { immediate: true }
);
</script>

<template>
  <BusinessWorkspace v-if="!selectedId" v-bind="$attrs" :title="title">
    <template #search>
      <el-form inline class="management-filter-form" @submit.prevent="loadList(1, pageSize)">
        <el-form-item :label="t('tradeProject.fields.projectNo')">
          <el-input
            v-model="keyword"
            :placeholder="t('tradeProject.filters.keyword')"
            clearable
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.status')">
          <el-select
            v-model="statusFilter"
            clearable
            :placeholder="t('tradeProject.fields.status')"
            style="width: 150px"
          >
            <el-option
              v-for="s in ['DRAFT', 'EFFECTIVE', 'COMPLETED', 'EXPIRED', 'TERMINATED']"
              :key="s"
              :value="s"
              :label="t('tradeProject.states.' + s)"
            />
          </el-select>
        </el-form-item>
        <el-form-item class="management-filter-actions">
          <el-button v-operation="'TradeProject.list'" type="primary" native-type="submit" :loading="loading">
            {{ t("tradeProject.actions.search") }}
          </el-button>
          <el-button v-operation="'TradeProject.list'" :disabled="loading" @click="resetFilters">
            {{ t("tradeProject.actions.reset") }}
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
        :rows="result.rows"
        :total="result.total"
        :columns="columns"
        :loading="loading"
        :excel-export="false"
        :paginate-locally="false"
        :empty-text="error ? t('tradeProject.messages.loadFailed') : t('masterData.empty')"
        row-key="id"
        @refresh="loadList()"
      >
        <template #actions>
          <el-button v-operation="'TradeProject.create'" type="primary" @click="openCreate">
            {{ t("tradeProject.actions.create") }}
          </el-button>
        </template>
        <template #status="{ row }">
          <el-tag class="app-status-tag" :type="rowStatusTone(row)">
            {{ t("tradeProject.states." + rowStatusKey(row)) }}
          </el-tag>
        </template>
        <template #projectNo="{ row }">
          <el-button v-operation="'TradeProject.list'" link type="primary" @click="openRow(asRow(row).id)">
            {{ asRow(row).projectNo }}
          </el-button>
        </template>
        <template #purchaseAmount="{ row }">{{ cellText(asRow(row).purchaseAmount) }}</template>
        <template #salesAmount="{ row }">{{ cellText(asRow(row).salesAmount) }}</template>
        <template #companyName="{ row }">{{ cellText(asRow(row).companyName) }}</template>
        <template #staffName="{ row }">{{ cellText(asRow(row).staffName) }}</template>
        <template #pagination>
          <AppPagination
            :current-page="currentPage"
            :page-size="pageSize"
            :total="result.total"
            :disabled="loading"
            layout="total, sizes, prev, pager, next, jumper"
            @update:current-page="value => loadList(value, pageSize)"
            @update:page-size="size => loadList(1, size)"
          />
        </template>
      </ManagementTable>
      <ProjectEditor
        v-if="editorOpen"
        v-model:visible="editorOpen"
        :project-kind="activePage.kind"
        :detail="editorDetail"
        :api="api"
        :options-api="optionsApi"
        :error-text="errorText"
        @saved="onSaved"
      />
    </template>
  </BusinessWorkspace>

  <TabbedDetailTemplate v-else v-bind="$attrs" master-data system-last>
    <template #header>
      <PageHeader
        :title="activeRevision?.header?.projectName ? String(activeRevision.header.projectName) : title"
        :breadcrumbs="[title, header?.projectNo || '—']"
        :back-label="t('tradeProject.actions.back')"
        :back-disabled="commandBusy"
        @back="closeDetail"
      >
        <template v-if="header" #meta>
          <el-tag effect="plain">{{ header.projectNo }}</el-tag>
          <el-tag class="app-status-tag" :type="rowStatusTone(header)">
            {{ t("tradeProject.states." + rowStatusKey(header)) }}
          </el-tag>
        </template>
        <template #actions>
          <el-button v-if="canDelete" v-operation="'TradeProject.delete'" type="danger" plain :disabled="commandBusy" @click="openDelete">
            {{ t("tradeProject.actions.delete") }}
          </el-button>
          <el-button v-if="canWithdraw" v-operation="'WorkflowInstance.withdraw'" type="warning" plain :loading="commandBusy" @click="doWithdraw">
            {{ t("tradeProject.actions.withdraw") }}
          </el-button>
          <el-button v-if="canDiscardChange" v-operation="'TradeProject.discardChange'" type="danger" plain :loading="commandBusy" @click="doDiscardChange">
            {{ t("tradeProject.actions.discardChange") }}
          </el-button>
          <el-button v-if="canTerminate" v-operation="'TradeProject.terminate'" type="danger" plain :disabled="commandBusy" @click="openTerminate">
            {{ t("tradeProject.actions.terminate") }}
          </el-button>
          <el-button v-if="canComplete" v-operation="'TradeProject.complete'" :loading="commandBusy" @click="doComplete">
            {{ t("tradeProject.actions.complete") }}
          </el-button>
          <el-button v-if="canReopen" v-operation="'TradeProject.reopen'" :loading="commandBusy" @click="doReopen">
            {{ t("tradeProject.actions.reopen") }}
          </el-button>
          <el-button v-if="canEdit" v-operation="'TradeProject.update'" :disabled="commandBusy" @click="openEdit">
            {{ t("tradeProject.actions.edit") }}
          </el-button>
          <el-button v-if="canChange" v-operation="'TradeProject.change'" type="primary" :loading="commandBusy" @click="doChange">
            {{ t("tradeProject.actions.change") }}
          </el-button>
          <el-button v-if="canSubmit" v-operation="'TradeProject.submit'" type="primary" :loading="commandBusy" @click="doSubmit">
            {{ t("tradeProject.actions.submit") }}
          </el-button>
          <el-button v-if="canSubmitChange" v-operation="'TradeProject.submitChange'" type="primary" :loading="commandBusy" @click="doSubmitChange">
            {{ t("tradeProject.actions.submitChange") }}
          </el-button>
        </template>
      </PageHeader>
    </template>

    <template #content>
      <FloatingError :title="error" />
      <div v-if="header && activeRevision" class="detail-profile-form">
        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("tradeProject.sections.basic") }}</h2></div>
          </template>
          <dl class="detail-field-grid">
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.projectNo") }}</dt>
              <dd>{{ cellText(header.projectNo) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.status") }}</dt>
              <dd>
                <el-tag class="app-status-tag" :type="rowStatusTone(header)">
                  {{ t("tradeProject.states." + rowStatusKey(header)) }}
                </el-tag>
              </dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.projectName") }}</dt>
              <dd>{{ cellText(activeRevision.header.projectName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.projectMode") }}</dt>
              <dd>{{ enumText("tradeProject.modes", activeRevision.header.projectMode) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.companyId") }}</dt>
              <dd>{{ cellText(activeRevision.header.companyName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.departmentId") }}</dt>
              <dd>{{ cellText(activeRevision.header.departmentName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.staffId") }}</dt>
              <dd>{{ cellText(activeRevision.header.staffName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.currency") }}</dt>
              <dd>{{ cellText(activeRevision.header.currency) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.localCurrency") }}</dt>
              <dd>{{ cellText(activeRevision.header.localCurrency) }} ({{ cellText(activeRevision.header.localRate) }})</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.report1Currency") }}</dt>
              <dd>{{ cellText(activeRevision.header.report1Currency) }} ({{ cellText(activeRevision.header.report1Rate) }})</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.report2Currency") }}</dt>
              <dd>{{ cellText(activeRevision.header.report2Currency) }} ({{ cellText(activeRevision.header.report2Rate) }})</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.tradeType") }}</dt>
              <dd>{{ cellText(activeRevision.header.tradeTypeName || activeRevision.header.tradeType) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.projectDate") }}</dt>
              <dd>{{ cellText(activeRevision.header.projectDate) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.effectiveDate") }}</dt>
              <dd>{{ cellText(activeRevision.header.effectiveDate) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.expiryDate") }}</dt>
              <dd>{{ cellText(activeRevision.header.expiryDate) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.customerId") }}</dt>
              <dd>{{ cellText(activeRevision.header.customerName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.supplierId") }}</dt>
              <dd>{{ cellText(activeRevision.header.supplierName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.trusterId") }}</dt>
              <dd>{{ cellText(activeRevision.header.trusterName) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.businessElements") }}</dt>
              <dd>{{ elementLabels(activeRevision.header.businessElements) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.purchaseAmount") }}</dt>
              <dd>{{ cellText(activeRevision.header.purchaseAmount) }}</dd>
            </div>
            <div class="detail-readonly-field">
              <dt>{{ t("tradeProject.fields.salesAmount") }}</dt>
              <dd>{{ cellText(activeRevision.header.salesAmount) }}</dd>
            </div>
            <div v-if="activeRevision.header.changeReason" class="detail-readonly-field detail-field-wide">
              <dt>{{ t("tradeProject.fields.changeReason") }}</dt>
              <dd>{{ cellText(activeRevision.header.changeReason) }}</dd>
            </div>
            <div class="detail-readonly-field detail-field-wide">
              <dt>{{ t("tradeProject.fields.remark") }}</dt>
              <dd>{{ cellText(activeRevision.header.remark) }}</dd>
            </div>
          </dl>
        </el-card>
      </div>
      <ProjectLineDialog
        v-if="lineDialogOpen"
        v-model:visible="lineDialogOpen"
        :side="lineSide"
        :initial="lineInitial"
        :options-api="optionsApi"
        :busy="commandBusy"
        :error="lineError"
        :error-text="errorText"
        @submit="saveLine"
      />
      <ProjectEditor
        v-if="editorOpen"
        v-model:visible="editorOpen"
        :project-kind="activePage.kind"
        :detail="editorDetail"
        :api="api"
        :options-api="optionsApi"
        :error-text="errorText"
        @saved="onSaved"
      />
      <ManagedDialog
        v-model="terminateOpen"
        :title="t('tradeProject.actions.terminate')"
        width="min(560px, calc(100vw - 32px))"
        :busy="commandBusy"
        :close-on-click-modal="false"
        @closed="terminateFormRef?.clearValidate()"
      >
        <FloatingError :title="terminateError" />
        <el-form
          ref="terminateFormRef"
          :model="terminateForm"
          :rules="terminateRules"
          :disabled="commandBusy"
          class="business-border-label-form"
          label-position="top"
          @submit.prevent="doTerminate"
        >
          <el-form-item :label="t('tradeProject.fields.terminationDate')" prop="date">
            <el-date-picker v-model="terminateForm.date" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="t('tradeProject.fields.terminationReason')" prop="reason">
            <el-input v-model="terminateForm.reason" type="textarea" :rows="3" maxlength="500" show-word-limit />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'TradeProject.terminate'" :disabled="commandBusy" @click="terminateOpen = false">
            {{ t("tradeProject.actions.cancel") }}
          </el-button>
          <el-button v-operation="'TradeProject.terminate'" type="danger" :loading="commandBusy" @click="doTerminate">
            {{ t("tradeProject.actions.terminate") }}
          </el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog
        v-model="removeLineOpen"
        :title="t('tradeProject.actions.remove')"
        width="min(480px, calc(100vw - 32px))"
        :busy="commandBusy"
        :close-on-click-modal="false"
        @opened="focusRemoveLineCancel"
      >
        <FloatingError :title="removeLineError" />
        <p>{{ t("tradeProject.messages.confirmRemoveLine") }}</p>
        <template #footer>
          <span ref="removeLineCancelRef">
            <el-button v-operation="'TradeProject.update'" :disabled="commandBusy" @click="removeLineOpen = false">
              {{ t("tradeProject.actions.cancel") }}
            </el-button>
          </span>
          <el-button v-operation="'TradeProject.update'" type="danger" :loading="commandBusy" @click="confirmRemoveLine">
            {{ t("tradeProject.actions.remove") }}
          </el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog
        v-model="deleteOpen"
        :title="t('tradeProject.actions.delete')"
        width="min(480px, calc(100vw - 32px))"
        :busy="commandBusy"
        :close-on-click-modal="false"
        @opened="focusDeleteCancel"
      >
        <FloatingError :title="deleteError" />
        <p>{{ t("tradeProject.messages.confirmDelete") }}</p>
        <template #footer>
          <span ref="deleteCancelRef">
            <el-button v-operation="'TradeProject.delete'" :disabled="commandBusy" @click="deleteOpen = false">
              {{ t("tradeProject.actions.cancel") }}
            </el-button>
          </span>
          <el-button v-operation="'TradeProject.delete'" type="danger" :loading="commandBusy" @click="confirmDelete">
            {{ t("tradeProject.actions.delete") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>

    <template v-if="detail" #tabs>
      <el-tabs v-model="activeTab">
        <el-tab-pane name="purLines" :label="`${t('tradeProject.tabs.purLines')} (${activeRevision?.purLines.length ?? 0})`">
          <div v-if="canEdit" class="project-line-toolbar">
            <el-button v-operation="'TradeProject.update'" type="primary" size="small" :disabled="commandBusy" @click="openAddLine('pur')">
              {{ t("tradeProject.actions.addPurLine") }}
            </el-button>
          </div>
          <VxeTable :data="activeRevision?.purLines ?? []" :row-config="{ keyField: 'id' }" border="inner" size="small">
            <VxeColumn field="detailCategory" :title="t('tradeProject.fields.detailCategory')" width="96">
              <template #default="{ row }">{{ enumText("tradeProject.categories", row.detailCategory) }}</template>
            </VxeColumn>
            <VxeColumn field="productName" :title="t('tradeProject.fields.productId')" min-width="130" />
            <VxeColumn field="contractQty" :title="t('tradeProject.fields.contractQty')" width="96" align="right" />
            <VxeColumn field="contractUnitName" :title="t('tradeProject.fields.contractUnitId')" width="84" />
            <VxeColumn field="taxPrice" :title="t('tradeProject.fields.taxPrice')" width="96" align="right" />
            <VxeColumn field="vatRate" :title="t('tradeProject.fields.vatRate')" width="84" align="right" />
            <VxeColumn field="taxAmt" :title="t('tradeProject.fields.taxAmt')" width="104" align="right" />
            <VxeColumn field="expectDeliveryDate" :title="t('tradeProject.fields.expectDeliveryDate')" width="112" />
            <VxeColumn field="batchNo" :title="t('tradeProject.fields.batchNo')" width="100" />
            <VxeColumn v-if="canEdit" :title="t('tradeProject.actions.operations')" width="110" fixed="right">
              <template #default="{ row, rowIndex }">
                <el-button v-operation="'TradeProject.update'" link type="primary" :disabled="commandBusy" @click="openEditLine('pur', row, rowIndex)">
                  {{ t("tradeProject.actions.edit") }}
                </el-button>
                <el-button v-operation="'TradeProject.update'" link type="danger" :disabled="commandBusy" @click="openRemoveLine('pur', rowIndex)">
                  {{ t("tradeProject.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
        </el-tab-pane>

        <el-tab-pane name="saleLines" :label="`${t('tradeProject.tabs.saleLines')} (${activeRevision?.saleLines.length ?? 0})`">
          <div v-if="canEdit" class="project-line-toolbar">
            <el-button v-if="canCopyPur" v-operation="'TradeProject.copyPurLines'" size="small" :loading="commandBusy" @click="doCopyPurLines">
              {{ t("tradeProject.actions.copyPurToSale") }}
            </el-button>
            <el-button v-operation="'TradeProject.update'" type="primary" size="small" :disabled="commandBusy" @click="openAddLine('sale')">
              {{ t("tradeProject.actions.addSaleLine") }}
            </el-button>
          </div>
          <VxeTable :data="activeRevision?.saleLines ?? []" :row-config="{ keyField: 'id' }" border="inner" size="small">
            <VxeColumn field="detailCategory" :title="t('tradeProject.fields.detailCategory')" width="96">
              <template #default="{ row }">{{ enumText("tradeProject.categories", row.detailCategory) }}</template>
            </VxeColumn>
            <VxeColumn field="productName" :title="t('tradeProject.fields.productId')" min-width="130" />
            <VxeColumn field="contractQty" :title="t('tradeProject.fields.contractQty')" width="96" align="right" />
            <VxeColumn field="contractUnitName" :title="t('tradeProject.fields.contractUnitId')" width="84" />
            <VxeColumn field="taxPrice" :title="t('tradeProject.fields.taxPrice')" width="96" align="right" />
            <VxeColumn field="vatRate" :title="t('tradeProject.fields.vatRate')" width="84" align="right" />
            <VxeColumn field="taxAmt" :title="t('tradeProject.fields.taxAmt')" width="104" align="right" />
            <VxeColumn field="expectDeliveryDate" :title="t('tradeProject.fields.expectDeliveryDate')" width="112" />
            <VxeColumn field="batchNo" :title="t('tradeProject.fields.batchNo')" width="100" />
            <VxeColumn v-if="canEdit" :title="t('tradeProject.actions.operations')" width="110" fixed="right">
              <template #default="{ row, rowIndex }">
                <el-button v-operation="'TradeProject.update'" link type="primary" :disabled="commandBusy" @click="openEditLine('sale', row, rowIndex)">
                  {{ t("tradeProject.actions.edit") }}
                </el-button>
                <el-button v-operation="'TradeProject.update'" link type="danger" :disabled="commandBusy" @click="openRemoveLine('sale', rowIndex)">
                  {{ t("tradeProject.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
        </el-tab-pane>

        <el-tab-pane name="contracts" :label="t('tradeProject.tabs.relatedContracts')">
          <el-empty :description="t('tradeProject.messages.contractsPendingStage2')" />
        </el-tab-pane>

        <el-tab-pane name="revisions" :label="t('tradeProject.tabs.revisions')">
          <VxeTable :data="revisions" border="inner" size="small">
            <VxeColumn field="revisionNo" :title="t('tradeProject.fields.revisionNo')" width="90" align="right" />
            <VxeColumn field="revisionKind" :title="t('tradeProject.fields.revisionKind')" width="110">
              <template #default="{ row }">{{ enumText("tradeProject.revisionKinds", row.revisionKind) }}</template>
            </VxeColumn>
            <VxeColumn field="revisionStatus" :title="t('tradeProject.fields.status')" width="120">
              <template #default="{ row }">{{ enumText("tradeProject.states", row.revisionStatus) }}</template>
            </VxeColumn>
            <VxeColumn field="purchaseAmount" :title="t('tradeProject.fields.purchaseAmount')" width="130" align="right" />
            <VxeColumn field="salesAmount" :title="t('tradeProject.fields.salesAmount')" width="130" align="right" />
            <VxeColumn field="changeReason" :title="t('tradeProject.fields.changeReason')" min-width="180" />
          </VxeTable>
        </el-tab-pane>

        <el-tab-pane name="approvals" :label="t('tradeProject.tabs.approvals')">
          <VxeTable :data="approvals" border="inner" size="small">
            <VxeColumn field="roundNo" :title="t('tradeProject.fields.roundNo')" width="80" align="right" />
            <VxeColumn field="purpose" :title="t('tradeProject.fields.purpose')" width="120" />
            <VxeColumn field="result" :title="t('tradeProject.fields.result')" width="120">
              <template #default="{ row }">{{ enumText("tradeProject.approvalResults", row.result) }}</template>
            </VxeColumn>
            <VxeColumn field="submittedAt" :title="t('tradeProject.fields.submittedAt')" min-width="160" />
            <VxeColumn field="completedAt" :title="t('tradeProject.fields.completedAt')" min-width="160" />
          </VxeTable>
        </el-tab-pane>
      </el-tabs>
    </template>

    <template #system>
      <RecordAuditDetails v-if="audit" :audit="audit" />
    </template>
  </TabbedDetailTemplate>
</template>

<style scoped>
.project-line-toolbar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-bottom: 8px;
}

.project-line-toolbar :deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
