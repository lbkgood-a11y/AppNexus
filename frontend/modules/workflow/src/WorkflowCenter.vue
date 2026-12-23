<script setup lang="ts">
import { VxeTable, VxeColumn } from "@appnexus/ui";
import { setErrorFeedback } from "@appnexus/ui";
import { AppPagination } from "@appnexus/ui";
import { FloatingError } from "@appnexus/ui";
import { InfoHint } from "@appnexus/ui";
import { AppIcon } from "@appnexus/icons";
import { computed, onActivated, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { useRouter, useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import {
  BusinessWorkspace,
  localizedText,
  ManagedDialog,
  ManagementTable,
  RecordAuditDetails,
  type ManagementColumn,
} from "@appnexus/ui";
import WorkflowDesigner from "./WorkflowDesigner.vue";
import ApprovalSummaryDescription from "./ApprovalSummaryDescription.vue";
import type { WorkflowApi, Definition, Capability, Row, BusinessConfiguration, WorkbenchOverview } from "./index";
/** 三工作区共享模板表格与反馈；只有已授权且已接通的动作才显示，任务权由后端逐次复核。 */
const props = defineProps<{
  /** 独立设计器入口只显示流程定义，任务入口不再混入编排Tab。 */
  workspace?: "tasks" | "designer";
  api: WorkflowApi;
  errorText: (e: unknown) => string;
}>();
const { t, locale } = useI18n();
const router = useRouter();
const route=useRoute();
const comment = ref("");
const tab = ref(props.workspace === "designer" ? (route.query.create==='1'?"definitions":"contracts") : "todo"),
  caps = ref<string[]>([]),
  businesses = ref<Capability[]>([]),
  rows = ref<Row[]>([]),
  definitions = ref<Definition[]>([]),
  loading = ref(false),
  busy = ref(false),
  error = ref(""),
  query = ref(""),
  submitted = ref(""),
  page = ref(1),
  size = ref(20);
const objectType = ref("");
const overview = ref<WorkbenchOverview>();
const workbenchTotal = ref(0);
const workbenchTypes = ref<string[]>([]);
const overdueOnly = ref(false);
const overviewTime = ref(Date.now());
let loadSequence = 0;

/** 截止时间由任务接口提供；无有效截止时间的任务不参与超时或截止排序。 */
function deadlineOf(row: Row) {
  return typeof row.deadline === "string" ? Date.parse(row.deadline) : NaN;
}

const approvalSummary = computed(() => [
  { key: "todo", count: overview.value?.todo, icon: "document", tone: "primary" },
  { key: "started", count: overview.value?.started, icon: "send", tone: "primary" },
  { key: "done", count: overview.value?.done, icon: "check", tone: "success" },
  { key: "overdue", count: overview.value?.overdue, icon: "history", tone: "danger" },
] as const);
const selectedCount = ref(0);
const deadlineDay = ref("");
const nearestDeadlines = computed(() => deadlineDay.value
  ? overview.value?.days.find(day => day.date === deadlineDay.value)?.items ?? []
  : overview.value?.nearest ?? []);
/** 服务端按浏览器时区返回本地日期；以本地午夜解释日期标签。 */
const deadlineDays = computed(() => {
  const formatter = new Intl.DateTimeFormat(locale.value, { weekday: "short" });
  return (overview.value?.days ?? []).map((day, index) => {
    const date = new Date(day.date + "T00:00:00");
    return { key: day.date, label: index === 0 ? t("workflow.deadlineToday") : formatter.format(date), day: date.getDate(), count: day.count };
  });
});
const startedOutcomes = computed(() => {
  const summary = overview.value;
  if (!summary) return undefined;
  const groups = [
    { key: "APPROVED", tone: "success" },
    { key: "REJECTED", tone: "danger" },
    { key: "RUNNING", tone: "primary" },
    { key: "WITHDRAWN", tone: "warning" },
    { key: "OTHER", tone: "info" },
  ].map(group => ({ ...group, count: summary.outcomes.find(row => row.outcome === group.key)?.count ?? 0 }));
  let cumulative = 0;
  const segments = groups.filter(group => group.count).map(group => {
    const start = cumulative;
    cumulative += group.count / summary.started * 100;
    return `var(--el-color-${group.tone}) ${start}% ${cumulative}%`;
  });
  return {
    count: summary.started,
    groups: groups.filter((group, index) => index < 3 || group.count),
    paint: segments.length ? `conic-gradient(${segments.join(",")})` : undefined,
  };
});

/** 概览卡片只切换现有视图；超时筛选沿用服务端本人待办范围。 */
function openApprovalSummary(view: string) {
  overdueOnly.value = view === "overdue";
  const targetView = view === "overdue" ? "todo" : view;
  if (tab.value === targetView) resetFilters();
  else tab.value = targetView;
}
const contracts=ref<BusinessConfiguration["documents"]>([]), contractDetail=ref<BusinessConfiguration["documents"][number]>();
const designer = ref(false),
  editing = ref<Definition>(),
  selectedTask = ref<Row>(),
  taskOpen = ref(false),
  detail = ref<Row>(),
  detailOpen = ref(false),
  historyDescriptionCollapsed = ref(false),
  historyDescriptionFullscreen = ref(false),
  values = ref<Record<string, string>>({}),
  recovery = ref(false),
  recoveryKind = ref("retry"),
  target = ref(""),
  actor = ref(""),
  reason = ref("");
const timeFormatter = computed(() => new Intl.DateTimeFormat(
  locale.value.startsWith("en") ? "en-US" : "zh-CN",
  { dateStyle: "short", timeStyle: "short" },
));
/** 时间列仅格式化有效服务端时间；缺省或无效值以占位符显示。 */
function formatTime(value: string) {
  const timestamp = Date.parse(value);
  return Number.isFinite(timestamp) ? timeFormatter.value.format(timestamp) : "—";
}
/** 较长单据标识采用中段省略展示，完整值由悬浮及键盘聚焦提示提供，不改变原值。 */
function formatCompactId(value?: string | null) {
  if (!value) return "—";
  return value.length > 16 ? `${value.slice(0, 8)}....${value.slice(-4)}` : value;
}
const historyStart = computed(() => (detail.value?.history as Row[] | undefined)
  ?.find(event => event.action === "STARTED"));
const historyInitiator = computed(() =>
  historyStart.value?.actorName || detail.value?.instance.audit?.createdByName);
const historyTasks = computed(() => (detail.value?.tasks ?? []) as Row[]);
const historyRelatedInstances = computed(() => ((detail.value?.relatedInstances ?? []) as Row[])
  .filter(instance => instance.id !== detail.value?.instance.id));
const historyTitle = computed(() =>
  detail.value?.approvalSummary?.title
  || historyNodes.value.find(node => node.state === "OPEN")?.node_name
  || historyNodes.value.at(-1)?.node_name
  || t("workflow.approvalHistory"));
const historyHasDescription = computed(() => Boolean(detail.value?.approvalSummary?.description?.trim()));
const historyDescriptionDialogTitle = computed(() =>
  detail.value?.approvalSummary?.title
    ? `${detail.value.approvalSummary.title} · ${t("workflow.taskDescription")}`
    : t("workflow.taskDescription"));

/** 表格已有对应记录时省略常规事件，保留异常、改派及未被表格覆盖的历史。 */
const historyAdditionalEvents = computed(() => {
  const tasksById = new Map(historyTasks.value.map(task => [task.id, task]));
  return ((detail.value?.history ?? []) as Row[]).filter(event => {
    if (event === historyStart.value && !event.detail) return false;
    const task = tasksById.get(event.target);
    if (!task) return true;
    if (event.action === "TASK_CREATED" && !event.detail) return false;
    return !(event.action === "TASK_COMPLETED" && task.state === "DONE" && task.decision === event.detail);
  });
});

/** 按实际生成的任务归并会签节点；待办优先，取消与完成分别显示。 */
const historyNodes = computed(() => {
  const nodes = new Map<string, Row>();
  for (const task of historyTasks.value) {
    const node = nodes.get(task.node_id);
    if (!node || task.state === "OPEN" || (node.state === "CANCELLED" && task.state === "DONE")) {
      nodes.set(task.node_id, task);
    }
  }
  return Array.from(nodes.values());
});
const historyRecords = computed(() => [
  ...(historyStart.value ? [{ ...historyStart.value, state: "DONE", isStart: true }] : []),
  ...historyTasks.value,
]);

/** 结果优先显示已保存的决定；进行中与待办统一使用主题色，完成与通过为成功色。 */
function historyState(state: string) {
  const label = state === "APPROVE" ? t("workflow.approve")
    : state === "REJECT" ? t("workflow.reject")
      : state === "SUBMIT" ? t("workflow.submit")
        : t("workflow.states." + state, state);
  const tone = state === "OPEN" || state === "RUNNING" ? "primary"
    : ["DONE", "APPROVED", "APPROVE", "SUBMIT"].includes(state) ? "success"
      : ["REJECTED", "REJECT"].includes(state) ? "danger"
        : state === "WITHDRAWN" ? "warning" : "info";
  const icon = state === "OPEN" || state === "RUNNING" ? "history"
    : tone === "danger" || state === "CANCELLED" || state === "WITHDRAWN" ? "close"
      : tone === "success" ? "check" : "information";
  return { tone, icon, label } as const;
}

/** 审批节点步骤状态映射，驳回以错误色标识，避免与正常完成混淆。 */
function historyStepStatus(node: Row) {
  if (node.decision === "REJECT") return "error";
  if (node.state === "OPEN") return "process";
  if (node.state === "DONE") return "success";
  return "wait";
}

/** 待办理记录使用表格行的主题色强调，不改变其排序或筛选。 */
function historyRowClass({ row }: { row: Row }) {
  return row.state === "OPEN" ? "approval-history-pending" : "";
}
const can = (a: string) => caps.value.includes(a);
const tabs = computed(() =>
  props.workspace === "designer"
    ? ["contracts", "definitions"]
    : [
        "todo",
        "started",
        "done",
        "copied",

        ...(can("operate") ? ["instances"] : []),
      ],
);
const title = computed(() => t("workflow.tabs." + tab.value));
const serverView = computed(() => tab.value !== "contracts" && tab.value !== "definitions");
const objectTypes = computed(() => workbenchTypes.value);
function clearFilters() {
  page.value = 1;
  query.value = "";
  submitted.value = "";
  objectType.value = "";
}
function resetFilters() {
  clearFilters();
  if (serverView.value) void loadView(false);
}
function submitFilters() {
  submitted.value = query.value;
  page.value = 1;
  if (serverView.value) void loadView(false);
}
function changeObjectType() {
  page.value = 1;
  void loadView(false);
}
function changePage(value: number) {
  if (value === page.value) return;
  page.value = value;
  if (serverView.value) void loadView(false);
}
function changeSize(value: number) {
  if (value === size.value) return;
  size.value = value;
  page.value = 1;
  if (serverView.value) void loadView(false);
}
const filtered = computed(() => {
  const q = submitted.value.trim().toLowerCase();
  return rows.value.filter(row => !q || [row.name, row.code, row.objectType].some(
    value => String(value || "").toLowerCase().includes(q),
  ));
});
const paged = computed(() => serverView.value ? rows.value
  : filtered.value.slice((page.value - 1) * size.value, page.value * size.value));
const total = computed(() => serverView.value ? workbenchTotal.value : filtered.value.length);
const columns = computed<ManagementColumn[]>(() =>
  tab.value === "contracts" ? [
    {key:"name",prop:"name",label:t("workflow.name"),minWidth:160},
    {key:"code",prop:"code",label:t("workflow.contractCode"),minWidth:190},
    {key:"version",prop:"version",label:t("businessObject.contractVersion"),width:110},
    {key:"objectType",prop:"objectType",label:t("workflow.objectType"),minWidth:140},
    {key:"operations",label:t("workflow.operations"),width:180,fixed:"right"},
  ] : tab.value === "definitions"
    ? [
        { key: "enabled", label: t("workflow.state"), width: 100 },
        {
          key: "objectType",
          prop: "objectType",
          label: t("workflow.objectType"),
          minWidth: 130,
        },
        { key: "name", prop: "name", label: t("workflow.name"), minWidth: 180 },
        { key: "mode", label: t("workflow.mode"), minWidth: 130 },
        {
          key: "published",
          prop: "published",
          label: t("workflow.publishedVersion"),
          width: 100,
        },
        {
          key: "operations",
          label: t("workflow.operations"),
          width: 180,
          fixed: "right",
        },
      ]
    : [
        { key: "state", label: t("workflow.state"), minWidth: 110 },
        {
          key: "object_type",
          prop: "object_type",
          label: t("workflow.objectType"),
          minWidth: 140,
        },
        {
          key: "object_id",
          prop: "object_id",
          label: t("workflow.objectId"),
          minWidth: 180,
        },
        {
          key: "node_id",
          prop: "node_name",
          label: t("workflow.node"),
          minWidth: 130,
        },
        { key: "created_at", label: t("workflow.recordCreated"), width: 150 },
        {
          key: "operations",
          label: t("workflow.operations"),
          width: 160,
          fixed: "right",
        },
      ],
);
async function load() {
  await loadView(true);
}
async function loadView(refreshOverview: boolean) {
  const sequence = ++loadSequence;
  loading.value = true;
  error.value = "";
  try {
    const [permissions, availableBusinesses] = await Promise.all([props.api.capabilities(), props.api.businesses()]);
    if (sequence !== loadSequence) return;
    caps.value = permissions;
    businesses.value = availableBusinesses;
    if (!tabs.value.includes(tab.value))
      tab.value = props.workspace === "designer" ? (route.query.create==='1'?"definitions":"contracts") : "todo";
    if(tab.value === "contracts"){
      const configuration = await props.api.configuration();
      if (sequence !== loadSequence) return;
      contracts.value = configuration.documents;
      rows.value=contracts.value.map((entry,index)=>({id:String(index),name:localizedText(locale.value,entry.profile.nameZh,entry.profile.nameEn),code:entry.dataContract?.code||entry.capability,version:entry.dataContract?.version||1,objectType:entry.profile.objectType}));
    } else if (tab.value === "definitions") {
      const loadedDefinitions = await props.api.definitions();
      if (sequence !== loadSequence) return;
      definitions.value = loadedDefinitions;
      rows.value = definitions.value.map((d) => ({
        ...d,
        ...JSON.parse(d.model),
      }));
    } else {
      const view = tab.value;
      const result = await props.api.workbench(view, {
        page: page.value, pageSize: size.value, keyword: submitted.value, objectType: objectType.value,
        overdue: view === "todo" && overdueOnly.value,
        zone: refreshOverview || !overview.value ? Intl.DateTimeFormat().resolvedOptions().timeZone : undefined,
      });
      if (sequence !== loadSequence) return;
      const lastPage = Math.max(1, Math.ceil(result.total / size.value));
      if (page.value > lastPage) {
        page.value = lastPage;
        await loadView(refreshOverview);
        return;
      }
      rows.value = result.items;
      workbenchTotal.value = result.total;
      workbenchTypes.value = result.objectTypes;
      if (result.overview) {
        overview.value = result.overview;
        if (!result.overview.days.some(day => day.date === deadlineDay.value)) deadlineDay.value = "";
      }
      overviewTime.value = Date.now();
    }
  } catch (e) {
    if (sequence === loadSequence) {
      rows.value = [];
      workbenchTotal.value = 0;
      if (refreshOverview) overview.value = undefined;
      await setErrorFeedback(error, props.errorText(e));
    }
  } finally {
    if (sequence === loadSequence) loading.value = false;
  }
}

watch(tab, () => {
  clearFilters();
  rows.value = [];
  workbenchTotal.value = 0;
  workbenchTypes.value = [];
  if (tab.value !== "todo") overdueOnly.value = false;
  void loadView(false);
});
onMounted(async()=>{await load();if(props.workspace==='designer'&&route.query.create==='1'&&can('edit'))openDesigner();});
onMounted(resumeApprovalTask);
onActivated(resumeApprovalTask);
onMounted(resumeApprovalInstance);
onActivated(resumeApprovalInstance);
async function run(action: () => Promise<void>) {
  busy.value = true;
  error.value = "";
  try {
    await action();
  } catch (e) {
    await setErrorFeedback(error, props.errorText(e));
  } finally {
    busy.value = false;
  }
}
function openDesigner(id?: string) {
  editing.value = definitions.value.find((d) => d.id === id);
  designer.value = true;
}
async function openTask(row: Row) {
  await run(async () => {
    selectedTask.value = await props.api.task(row.id);
    values.value = {};
    comment.value = selectedTask.value?.task.comment || "";
    taskOpen.value = true;
  });
}
async function openDetail(row: Row) {
  await run(async () => {
    detail.value = await props.api.detail(row.instance_id || row.id);
    historyDescriptionCollapsed.value = false;
    historyDescriptionFullscreen.value = false;
    detailOpen.value = true;
  });
}
watch(detailOpen, open => {
  if (!open) historyDescriptionFullscreen.value = false;
});
async function complete(action: string) {
  await run(async () => {
    await props.api.complete(
      selectedTask.value!.task.id,
      action,
      values.value,
      comment.value,
    );
    ElMessage.success(t("workflow.saved"));
    if (action !== "SAVE") taskOpen.value = false;
    await load();
  });
}
const approvalDocumentRoute = computed(() => {
  const task = selectedTask.value;
  return task?.document?.configured ? task.document.route : task?.business.route;
});

/** 返回工作台时重新读取任务，已转派或失去权限的任务由原接口拒绝。 */
function resumeApprovalTask() {
  const history = router.options.history;
  const taskId = history.state.resumeApprovalTask;
  if (props.workspace === "designer" || typeof taskId !== "string") return;
  history.replace(route.fullPath, { resumeApprovalTask: null });
  void openTask({ id: taskId });
}

/** 返回流程历史时重新读取仍有权查看的实例。 */
function resumeApprovalInstance() {
  const history = router.options.history;
  const id = history.state.resumeApprovalInstance;
  if (props.workspace === "designer" || typeof id !== "string") return;
  const previousTab = history.state.resumeApprovalInstanceTab;
  history.replace(route.fullPath, { resumeApprovalInstance: null, resumeApprovalInstanceTab: null });
  if (typeof previousTab === "string") tab.value = previousTab;
  void openDetail({ id });
}

/** 发起人可从流程历史打开已经通过单独准入校验的原单。 */
async function instanceDocumentRoute() {
  const current = detail.value;
  const path = current?.document?.route;
  if (!current || typeof path !== "string" || !path.startsWith("/") || path.startsWith("//") || path.includes("\\")) return;
  const instance = current.instance;
  const history = router.options.history;
  history.replace(route.fullPath, { resumeApprovalInstance: instance.id, resumeApprovalInstanceTab: tab.value });
  const failure = await router.push({
    path, query: { objectId: instance.object_id, objectVersion: String(instance.object_version), instanceId: instance.id },
    state: { fromApprovalInstance: instance.id },
  });
  if (!failure) detailOpen.value = false;
  else history.replace(route.fullPath, { resumeApprovalInstance: null, resumeApprovalInstanceTab: null });
}

/** 详情入口由服务端解析，单据标识与版本来自本次审批实例。 */
async function businessRoute() {
  const task = selectedTask.value;
  const path = approvalDocumentRoute.value;
  if (!task || typeof path !== "string" || !path.startsWith("/") || path.startsWith("//") || path.includes("\\")) return;
  const query = { objectId: task.instance.object_id, taskId: task.task.id };
  if (task.document?.configured) {
    router.options.history.replace(route.fullPath, { resumeApprovalTask: task.task.id });
  }
  const failure = await router.push(task.document?.configured
    ? { path, query: { ...query, objectVersion: String(task.instance.object_version) }, state: { fromApprovalTask: task.task.id } }
    : { path, query });
  if (!failure) taskOpen.value = false;
  else if (task.document?.configured) router.options.history.replace(route.fullPath, { resumeApprovalTask: null });
}
function openRecovery(kind: string, id: string) {
  recoveryKind.value = kind;
  target.value = id;
  reason.value = "";
  actor.value = "";
  recovery.value = true;
}
async function recover() {
  if (
    !reason.value.trim() ||
    (recoveryKind.value === "reassign" && !actor.value.trim())
  )
    return;
  await run(async () => {
    if (recoveryKind.value === "retry")
      await props.api.retry(target.value, reason.value);
    else if (recoveryKind.value === "reassign")
      await props.api.reassign(target.value, actor.value, reason.value);
    else if (recoveryKind.value === "withdraw")
      await props.api.withdraw(target.value, reason.value);
    else {
      const d = definitions.value.find((d) => d.id === target.value)!;
      await props.api.disable(d.id, d.revision, reason.value);
    }
    recovery.value = false;
    ElMessage.success(t("workflow.saved"));
    if (detailOpen.value)
      detail.value = await props.api.detail(detail.value!.instance.id);
    await load();
  });
}
</script>
<template>
  <div class="management-page workflow-center" :class="{ 'approval-workbench': workspace !== 'designer' }">
    <WorkflowDesigner
      v-if="workspace === 'designer' && designer"
      :key="editing?.id || 'new'"
      :definition="editing"
      :api="api"
      :businesses="businesses"
      :can-edit="can('edit')"
      :can-publish="can('publish')"
      :error-text="errorText"
      @saved="load"
      @close="designer = false"
    />
    <ManagedDialog :model-value="!!contractDetail" :title="t('workflow.contractFields')" width="760px" @update:model-value="contractDetail=undefined"><template #title><span class="info-hint-title">{{t('workflow.contractFields')}}<InfoHint :content="t('workflow.contractOrderHint')" /></span></template>
      <div v-if="contractDetail" class="contract-detail">
        <p>{{contractDetail.dataContract?.code}} / v{{contractDetail.dataContract?.version}}</p>
        <vxe-table :column-config="{ resizable: true }"  :data="contractDetail.profile.fields" border="inner"><vxe-column field="key" :title="t('workflow.fieldCode')"/><vxe-column :title="t('workflow.name')"><template #default="{row}">{{locale.startsWith('zh')?row.nameZh:row.nameEn}}</template></vxe-column><vxe-column field="type" :title="t('workflow.contractType')"/><vxe-column field="unitZh" :title="t('workflow.contractUnit')"/></vxe-table>
        
      </div>
    </ManagedDialog>
    <header v-if="workspace !== 'designer'" class="page-header approval-banner" data-page-banner>
      <AppIcon name="layers" :size="24" />
      <h1>{{ t("workflow.approvalWorkbench") }}</h1>
      <p>{{ t("workflow.approvalWorkbenchDescription") }}</p>
    </header>
    <div class="workflow-workspace-layout" :class="{ 'is-approval-layout': workspace !== 'designer' }" :data-layout-grid="workspace !== 'designer' ? '' : undefined">
    <div class="workflow-main">
      <section v-if="workspace !== 'designer'" class="approval-overview" :aria-label="t('workflow.approvalWorkbench')">
        <div class="approval-summary">
          <el-button v-for="item in approvalSummary" :key="item.key"
            class="approval-summary-card" :data-tone="item.tone"
            :aria-pressed="item.key === 'overdue' ? overdueOnly : tab === item.key && !overdueOnly"
            @click="openApprovalSummary(item.key)">
            <span class="approval-summary-icon"><AppIcon :name="item.icon" :size="21" /></span>
            <span class="approval-summary-copy">
              <strong>{{ item.count ?? '—' }}</strong>
              <span>{{ t(item.key === 'overdue' ? 'workflow.overdueTasks' : 'workflow.tabs.' + item.key) }}</span>
            </span>
            <AppIcon name="arrowRight" :size="16" />
          </el-button>
        </div>
      </section>
    <BusinessWorkspace
      class="workflow-workspace"
      :compact-search="workspace !== 'designer'"
      :hide-banner="workspace !== 'designer'"
      :search-title="t('workflow.query')"
      :title="
        t(workspace === 'designer' ? 'workflow.designer' : 'workflow.approvalWorkbench')
      "
      :description="workspace !== 'designer' ? t('workflow.approvalWorkbenchDescription') : undefined"
      ><template #navigation
        ><el-tabs v-model="tab" class="workflow-tabs"
          ><el-tab-pane
            v-for="view in tabs"
            :key="view"
            :name="view"
            :label="workspace==='designer'?`${view==='contracts'?1:2}. ${t('workflow.tabs.'+view)}`:t('workflow.tabs.'+view)" /></el-tabs></template
      ><template
        v-if="error && !designer && !taskOpen && !detailOpen && !recovery"
        #feedback
        ><FloatingError type="error" :title="error" scope="error" :closable="false"
          ><el-button link @click="load">{{
            t("account.retry")
          }}</el-button></FloatingError></template
      ><template #search
        ><div class="management-filter" :class="{ 'approval-filter': workspace !== 'designer' }">
          <el-form
            inline
            @submit.prevent="submitFilters"
            ><el-form-item v-if="workspace !== 'designer'" :label="t('workflow.objectType')">
              <el-select v-model="objectType" class="workflow-object-type" clearable filterable
                :aria-label="t('workflow.objectType')" :placeholder="t('workflow.allObjectTypes')"
                :disabled="loading || !objectTypes.length" @change="changeObjectType">
                <el-option v-for="type in objectTypes" :key="type" :label="type" :value="type" />
              </el-select>
            </el-form-item>
            <el-form-item class="workflow-query-field" :label="workspace === 'designer' ? t('workflow.query') : undefined"
              ><el-input v-model="query" :aria-label="t('workflow.query')" :placeholder="t('workflow.queryPlaceholder')" :maxlength="200" clearable
            /></el-form-item>
            <div class="management-filter-actions">
              <el-button type="primary" native-type="submit"><AppIcon name="search" :size="16" />{{
                t("administration.search")
              }}</el-button
              ><el-button
                @click="resetFilters"
                ><AppIcon name="refresh" :size="16" />{{ t("management.reset") }}</el-button
              >
            </div></el-form
          >
        </div></template
      ><template #data
        ><div class="workflow-data">
        <div class="approval-table">
        <ManagementTable
          embedded
          :title="title"
          :rows="paged"
          :columns="columns"
          :total="total"
          :loading="loading"
          :busy="busy"
          :empty-text="t('workflow.empty')"
          @refresh="load"
          @selection-change="selectedCount = $event"
          ><template #titleHelp><InfoHint v-if="!serverView && rows.length === 100" :content="t('workflow.limitHint')" /><InfoHint v-if="tab==='contracts'" :content="t('workflow.contractSourceHint')" /></template><template #actions
            ><el-button
              v-if="tab === 'definitions' && can('edit')"
              type="primary"
              v-operation="'WorkflowDefinition.save'" @click="openDesigner()"
              >{{ t("workflow.newDefinition") }}</el-button
            ></template
          ><template #mode="{ row }">{{
            t("workflow.modes." + row.mode)
          }}</template
          ><template #enabled="{ row }"
            ><el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{
              t(row.enabled ? "workflow.enabled" : "workflow.disabled")
            }}</el-tag></template
          ><template #state="{ row }"
            ><el-tag class="app-status-tag">{{
              t("workflow.states." + row.state, row.state)
            }}</el-tag></template
          ><template #created_at="{ row }">
            {{ row.created_at ? formatTime(row.created_at) : "—" }}
          </template><template #operations="{ row }"
            ><template v-if="tab==='contracts'"><el-button link @click="contractDetail=contracts[Number(row.id)]">{{t('workflow.contractFields')}}</el-button></template><template v-else-if="tab === 'definitions'"
              ><el-button link type="primary" v-operation="'WorkflowDefinition.save'" @click="openDesigner(row.id)">{{
                t("workflow.design")
              }}</el-button
              ><el-button v-if="row.published" link @click="router.push({path:'/business-objects/workbench',query:{type:row.objectType}})">{{t('workflow.configureBinding')}}</el-button><el-button
                v-if="can('publish') && row.enabled"
                link
                type="danger"
                v-operation="'WorkflowDefinition.disable'" @click="openRecovery('disable', row.id)"
                >{{ t("workflow.disable") }}</el-button
              ></template
            ><template v-else
              ><el-button v-operation="'WorkflowTask.read'"
                v-if="tab === 'todo'"
                link
                type="primary"
                @click="openTask(row)"
                >{{ t("workflow.process") }}</el-button
              ><el-button
                v-if="tab === 'started' && row.state === 'RUNNING'"
                link
                v-operation="'WorkflowInstance.withdraw'" @click="openRecovery('withdraw', row.id)"
                >{{ t("workflow.withdraw") }}</el-button
              ><el-button v-operation="'WorkflowInstance.read'" link @click="openDetail(row)">{{
                t("workflow.approvalHistory")
              }}</el-button></template
            ></template
          ><template #pagination
            ><div class="workflow-pagination">
            <span v-if="workspace !== 'designer'" class="workflow-selection" aria-live="polite">
              {{ t("workflow.selectedTasks", { count: selectedCount }) }}
            </span>
            <AppPagination
              :current-page="page" @update:current-page="changePage"
              :page-size="size" @update:page-size="changeSize"
              :page-sizes="[20, 50, 100]"
              layout="total, sizes, prev, pager, next"
              :total="total" /></div></template></ManagementTable
        >
        </div>
        </div></template
    ></BusinessWorkspace>
    </div>
        <aside v-if="workspace !== 'designer'" class="approval-sidebar">
          <el-card shadow="never">
            <template #header>
              <span class="approval-deadline-heading"><AppIcon name="send" :size="17" />{{ t("workflow.commonLaunches") }}</span>
            </template>
            <div class="approval-launches">
              <slot name="launch-shortcuts" />
              <p class="approval-deadline-empty">{{ t("workflow.launchHint") }}</p>
            </div>
          </el-card>
          <el-card class="approval-outcomes" shadow="never">
            <template #header>
              <span class="approval-deadline-heading"><AppIcon name="organization" :size="17" />{{ t("workflow.startedOutcomes") }}</span>
            </template>
            <div v-if="startedOutcomes" class="approval-outcomes-body">
              <div class="approval-outcome-ring" :style="{ background: startedOutcomes.paint }" aria-hidden="true">
                <strong>{{ startedOutcomes.count === 100 ? "≥100" : startedOutcomes.count }}</strong>
              </div>
              <ul :aria-label="t('workflow.startedOutcomes')">
                <li v-for="entry in startedOutcomes.groups" :key="entry.key">
                  <span class="approval-outcome-dot" :data-tone="entry.tone" aria-hidden="true"></span>
                  <span>{{ t(entry.key === "OTHER" ? "workflow.otherOutcome" : "workflow.states." + entry.key) }}</span>
                  <strong>{{ entry.count }}</strong>
                </li>
              </ul>
            </div>
            <p v-else class="approval-deadline-empty">{{ t("workflow.startedOutcomesUnavailable") }}</p>
          </el-card>
          <el-card class="approval-deadlines" shadow="never">
            <template #header>
              <span class="approval-deadline-heading"><AppIcon name="history" :size="17" />{{ t("workflow.deadlineCalendar") }}</span>
            </template>
            <div class="approval-calendar" role="group" :aria-label="t('workflow.deadlineCalendar')">
              <el-button v-for="day in deadlineDays" :key="day.key" class="approval-calendar-day"
                :aria-pressed="deadlineDay === day.key"
                :aria-label="t('workflow.deadlineDayLabel', { label: day.label, day: day.day, count: day.count })"
                @click="deadlineDay = deadlineDay === day.key ? '' : day.key">
                <span>{{ day.label }}</span>
                <strong>{{ day.day }}</strong>
                <span v-if="day.count" class="approval-calendar-dot" aria-hidden="true"></span>
              </el-button>
            </div>
            <ul v-if="nearestDeadlines.length">
              <li v-for="entry in nearestDeadlines" :key="entry.id">
                <strong>{{ entry.node_name || entry.object_type }}</strong>
                <time :datetime="entry.deadline" :class="{ 'is-overdue': deadlineOf(entry) <= overviewTime }">
                  {{ formatTime(entry.deadline) }}
                </time>
              </li>
            </ul>
            <p v-else class="approval-deadline-empty">
              {{ t(!overview ? "workflow.taskDeadlinesUnavailable" : deadlineDay ? "workflow.noTaskDeadlinesOnDay" : "workflow.noTaskDeadlines") }}
            </p>
          </el-card>
          <el-card class="approval-announcements" shadow="never">
            <template #header>
              <span class="approval-deadline-heading"><AppIcon name="information" :size="17" />{{ t("workflow.announcements") }}</span>
            </template>
            <p class="approval-deadline-empty">{{ t("workflow.builtInNotices") }}</p>
            <ul class="approval-notices">
              <li>{{ t("workflow.noticeOverdue") }}</li>
              <li>{{ t("workflow.noticeProgress") }}</li>
            </ul>
          </el-card>
        </aside>
    </div>
    <ManagedDialog
      v-model="taskOpen"
      :title="selectedTask?.approvalSummary?.title || selectedTask?.node.name || t('workflow.process')"
      width="min(960px, calc(100vw - 32px))"
      top="16px"
      :busy="busy"
    >
      <template #title>
        <div class="approval-task-heading">
          <span>{{ selectedTask?.approvalSummary?.title || selectedTask?.node.name || t("workflow.process") }}</span>
          <el-tag v-if="selectedTask" class="app-status-tag" size="small"
            :type="selectedTask.task.state === 'OPEN' ? 'warning' : historyState(selectedTask.task.state).tone">
            {{ historyState(selectedTask.task.state).label }}
          </el-tag>
        </div>
      </template>
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
      <div v-if="selectedTask" class="approval-task">
        <section>
          <div class="approval-task-section-heading">
            <h3>{{ t("workflow.taskBasicInfo") }}</h3>
            <el-button v-if="approvalDocumentRoute" v-operation="'WorkflowTask.read'"
              link type="primary" :disabled="busy" @click="businessRoute">
              {{ t("workflow.viewBusinessDocument") }}
              <AppIcon name="externalLink" :size="16" />
            </el-button>
          </div>
          <dl class="approval-task-meta">
            <div v-if="selectedTask.instance.audit?.createdByName">
              <dt>{{ t("workflow.initiator") }}</dt><dd>{{ selectedTask.instance.audit.createdByName }}</dd>
            </div>
            <div><dt>{{ t("workflow.startedAt") }}</dt><dd>{{ formatTime(selectedTask.instance.created_at) }}</dd></div>
            <div><dt>{{ t("workflow.objectType") }}</dt><dd>{{ selectedTask.instance.object_type }}</dd></div>
            <div><dt>{{ t("workflow.objectId") }}</dt><dd>{{ selectedTask.instance.object_id }}</dd></div>
          </dl>
        </section>

        <section>
          <h3>{{ t("workflow.taskDescription") }}</h3>
          <div class="approval-task-description">
            <ApprovalSummaryDescription v-if="selectedTask.approvalSummary?.description?.trim()"
              :description="selectedTask.approvalSummary.description" :markdown="selectedTask.approvalSummary.markdown" />
            <p v-else class="approval-task-node-meta">{{ t("workflow.taskDescriptionEmpty") }}</p>
          </div>
        </section>

        <section>
          <h3>{{ t("workflow.approvalProgress") }}</h3>
          <!-- 任务详情只返回当前任务和实例摘要，无法推断其他分支或后续节点。 -->
          <el-timeline class="approval-task-timeline">
            <el-timeline-item type="success" hide-timestamp>
              <template #dot><span class="approval-task-dot is-complete"><AppIcon name="check" :size="14" /></span></template>
              <strong>{{ t("workflow.audit.STARTED") }}</strong>
              <div class="approval-task-node-meta">{{ formatTime(selectedTask.instance.created_at) }}</div>
            </el-timeline-item>
            <el-timeline-item type="primary" hide-timestamp>
              <template #dot>
                <span class="approval-task-dot" :class="{ 'is-current': selectedTask.task.state === 'OPEN' }">
                  <AppIcon v-if="selectedTask.task.state !== 'OPEN'" :name="historyState(selectedTask.task.state).icon" :size="14" />
                </span>
              </template>
              <div class="approval-task-node" :class="{ 'is-current': selectedTask.task.state === 'OPEN' }"
                :aria-current="selectedTask.task.state === 'OPEN' ? 'step' : undefined">
                <div class="approval-task-heading">
                  <strong>{{ selectedTask.node.name }}</strong>
                  <el-tag v-if="selectedTask.task.state === 'OPEN'" class="app-status-tag" size="small">{{ t("workflow.currentNode") }}</el-tag>
                </div>
                <div v-if="selectedTask.task.actorName" class="approval-task-node-meta">
                  {{ t("workflow.actor") }} · {{ selectedTask.task.actorName }}
                </div>
              </div>
            </el-timeline-item>
            <el-timeline-item hollow hide-timestamp>
              <template v-if="selectedTask.instance.ended_at" #dot>
                <span class="approval-task-dot is-complete"><AppIcon name="check" :size="14" /></span>
              </template>
              <strong>{{ t("workflow.kinds.END") }}</strong>
              <div v-if="selectedTask.instance.ended_at" class="approval-task-node-meta">{{ formatTime(selectedTask.instance.ended_at) }}</div>
            </el-timeline-item>
          </el-timeline>
        </section>

        <section>
          <h3>{{ t("workflow.comment") }}</h3>
          <el-form class="business-border-label-form approval-task-form" label-position="top">
            <el-form-item v-for="field in selectedTask.business.inputs || []" :key="field"
              :label="field" :required="selectedTask.node.required?.includes(field)">
              <el-input v-model="values[field]" maxlength="2000" />
            </el-form-item>
            <el-form-item data-form-style="special">
              <el-input v-model="comment" type="textarea" :rows="4" maxlength="2000" show-word-limit
                :aria-label="t('workflow.comment')" :placeholder="t('workflow.commentPlaceholder')" />
            </el-form-item>
          </el-form>
        </section>
      </div>
      <template #footer>
        <div v-if="selectedTask" class="approval-task-actions">
          <template v-if="selectedTask.node.kind === 'HANDLE'">
            <el-button v-operation="'WorkflowTask.complete'" :loading="busy" @click="complete('SAVE')">
              {{ t("workflow.save") }}
            </el-button>
            <el-button v-operation="'WorkflowTask.complete'" type="primary" :loading="busy" @click="complete('SUBMIT')">
              {{ t("workflow.submit") }}
            </el-button>
          </template>
          <template v-else>
            <el-popconfirm :title="t('workflow.confirmReject')" @confirm="complete('REJECT')">
              <template #reference>
                <el-button v-operation="'WorkflowTask.complete'" type="danger" plain :disabled="busy">
                  {{ t("workflow.reject") }}
                </el-button>
              </template>
            </el-popconfirm>
            <el-button v-operation="'WorkflowTask.complete'" type="primary" :loading="busy" @click="complete('APPROVE')">
              {{ t("workflow.approve") }}
            </el-button>
          </template>
        </div>
      </template>
    </ManagedDialog>
    <ManagedDialog
      v-model="detailOpen"
      :title="t('workflow.approvalHistory')"
      width="min(1200px, calc(100vw - 32px))"
    >
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
      <div v-if="detail" class="approval-history">
        <header class="approval-history-header">
          <div class="approval-history-heading">
            <span class="approval-history-document"><AppIcon name="document" :size="22" /></span>
            <div class="approval-history-identity">
              <div class="approval-history-title">
                <h3>{{ historyTitle }}</h3>
                <el-tag class="app-status-tag" size="small" :type="historyState(detail.instance.result || detail.instance.state).tone">
                  {{ historyState(detail.instance.result || detail.instance.state).label }}
                </el-tag>
              </div>
              <dl class="approval-history-meta">
                <div><dt>{{ t("workflow.initiator") }}</dt><dd>{{ historyInitiator || "—" }}</dd></div>
                <div><dt>{{ t("workflow.recordCreated") }}</dt><dd>{{ formatTime(detail.instance.created_at) }}</dd></div>
                <div><dt>{{ t("workflow.publishedVersion") }}</dt><dd>{{ detail.instance.definition_version ?? "—" }}</dd></div>
                <div>
                  <dt>{{ t("workflow.objectId") }}</dt>
                  <dd>
                    <el-tooltip
                      :content="String(detail.instance.object_id || '')"
                      :disabled="!detail.instance.object_id || String(detail.instance.object_id).length <= 16"
                      placement="top"
                    >
                      <span
                        class="approval-history-object-id"
                        :tabindex="detail.instance.object_id && String(detail.instance.object_id).length > 16 ? 0 : undefined"
                      >{{ formatCompactId(detail.instance.object_id) }}</span>
                    </el-tooltip>
                  </dd>
                </div>
              </dl>
            </div>
          </div>
          <div v-if="detail.document?.route" class="approval-history-header-actions">
            <el-button
              v-operation="'WorkflowInstance.read'"
              type="primary"
              plain
              :disabled="busy"
              @click="instanceDocumentRoute"
            >
              <span>{{ t("workflow.openDocument") }}</span>
              <AppIcon class="approval-history-link-icon" name="externalLink" :size="15" />
            </el-button>
          </div>
        </header>

        <section v-if="historyHasDescription" class="approval-history-section">
          <div class="approval-history-section-header">
            <h3>{{ t("workflow.taskDescription") }}</h3>
            <div class="approval-history-section-tools">
              <el-tooltip :content="t('workflow.fullscreenDescription')">
                <el-button
                  text
                  class="approval-history-tool-btn"
                  :aria-label="t('workflow.fullscreenDescription')"
                  @click="historyDescriptionFullscreen = true"
                >
                  <AppIcon name="fullscreen" :size="16" />
                </el-button>
              </el-tooltip>
              <el-tooltip :content="t(historyDescriptionCollapsed ? 'workflow.expandDescription' : 'workflow.collapseDescription')">
                <el-button
                  text
                  class="approval-history-tool-btn"
                  :aria-expanded="!historyDescriptionCollapsed"
                  :aria-label="t(historyDescriptionCollapsed ? 'workflow.expandDescription' : 'workflow.collapseDescription')"
                  @click="historyDescriptionCollapsed = !historyDescriptionCollapsed"
                >
                  <AppIcon :name="historyDescriptionCollapsed ? 'arrowDown' : 'arrowUp'" :size="16" />
                </el-button>
              </el-tooltip>
            </div>
          </div>
          <div v-show="!historyDescriptionCollapsed" class="approval-history-description">
            <ApprovalSummaryDescription
              :description="detail.approvalSummary.description"
              :markdown="detail.approvalSummary.markdown"
            />
          </div>
        </section>

        <section class="approval-history-section">
          <h3>{{ t("workflow.approvalProgress") }}</h3>
          <div class="approval-history-steps" tabindex="0" role="group" :aria-label="t('workflow.approvalProgress')">
            <el-steps :space="100 / (historyNodes.length + 2) + '%'">
              <el-step status="success" :title="t('workflow.audit.STARTED')"
                :description="[historyInitiator, formatTime(detail.instance.created_at)].filter(Boolean).join(' · ')" />
              <el-step v-for="node in historyNodes" :key="node.node_id"
                :status="historyStepStatus(node)"
                :title="node.node_name"
                :description="[t('workflow.states.' + node.state, node.state), node.actorName].filter(Boolean).join(locale.startsWith('zh') ? '：' : ': ')">
                <template v-if="node.state !== 'DONE' || node.decision === 'REJECT'" #icon>
                  <AppIcon :name="historyState(node.decision || node.state).icon" :size="15" />
                </template>
              </el-step>
              <el-step :status="detail.instance.result === 'REJECTED' ? 'error' : detail.instance.state === 'ENDED' ? 'success' : 'wait'"
                :title="t('workflow.kinds.END')">
                <template v-if="detail.instance.state !== 'ENDED'" #icon>
                  <span class="approval-history-step-dot" aria-hidden="true" />
                </template>
              </el-step>
            </el-steps>
          </div>
        </section>

        <section class="approval-history-section">
          <h3>{{ t("workflow.approvalRecords") }}</h3>
          <div class="approval-history-table">
            <vxe-table :column-config="{ resizable: true }" :data="historyRecords"
              :row-class-name="historyRowClass" border="inner">
              <vxe-column type="seq" :title="t('workflow.approvalSequence')" width="70" align="center" />
              <vxe-column :title="t('workflow.node')" min-width="150" show-overflow>
                <template #default="{ row }">{{ row.isStart ? t("workflow.audit.STARTED") : row.node_name }}</template>
              </vxe-column>
              <vxe-column :title="t('workflow.actor')" min-width="110" show-overflow>
                <template #default="{ row }">{{ (row.isStart ? historyInitiator : row.actorName) || (row.actor ? t("referenceName.unavailable") : "—") }}</template>
              </vxe-column>
              <vxe-column :title="t('workflow.result')" min-width="135">
                <template #default="{ row }">
                  <el-tag class="app-status-tag" size="small" :type="historyState(row.decision || row.state).tone">
                    <span class="approval-history-tag">
                      <AppIcon :name="historyState(row.decision || row.state).icon" :size="14" />
                      {{ historyState(row.decision || row.state).label }}
                    </span>
                  </el-tag>
                </template>
              </vxe-column>
              <vxe-column :title="t('workflow.comment')" min-width="160" show-overflow>
                <template #default="{ row }">{{ row.isStart ? t("workflow.approvalSubmitted") : row.comment || "—" }}</template>
              </vxe-column>
              <vxe-column :title="t('workflow.approvalProcessedAt')" min-width="175">
                <template #default="{ row }">{{ formatTime(row.isStart ? row.created_at : row.completed_at) }}</template>
              </vxe-column>
              <vxe-column v-if="can('operate')" :title="t('workflow.operations')" min-width="135">
                <template #default="{ row }">
                  <el-button v-if="row.state === 'OPEN'" link type="primary" v-operation="'WorkflowTask.reassign'"
                    @click="openRecovery('reassign', row.id)">{{ t("workflow.reassign") }}</el-button>
                </template>
              </vxe-column>
            </vxe-table>
          </div>
        </section>

        <el-collapse v-if="historyRelatedInstances.length || historyAdditionalEvents.length || detail.jobs?.length">
          <el-collapse-item v-if="historyRelatedInstances.length" name="related" :title="t('workflow.relatedInstances')">
            <vxe-table :column-config="{ resizable: true }"  :data="historyRelatedInstances"
               border="inner"><vxe-column
                field="definition_version"
                :title="t('workflow.publishedVersion')"
              /><vxe-column
                field="state"
                :title="t('workflow.state')"
              /><vxe-column
                field="result"
                :title="t('workflow.result')"
              /><vxe-column :title="t('workflow.operations')"
                ><template #default="{ row }"
                  ><el-button v-operation="'WorkflowInstance.read'" link @click="openDetail(row)">{{
                    t("workflow.approvalHistory")
                  }}</el-button></template
                ></vxe-column
              ></vxe-table
            >
          </el-collapse-item>
          <el-collapse-item v-if="historyAdditionalEvents.length" name="events" :title="t('workflow.history')">
            <el-timeline
              ><el-timeline-item
                v-for="(event, i) in historyAdditionalEvents"
                :key="i"
                :timestamp="formatTime(event.created_at)"
                >{{ t("workflow.audit." + event.action, event.action) }}
                {{ event.detail }}</el-timeline-item
              ></el-timeline
            >
          </el-collapse-item>
          <el-collapse-item v-if="detail.jobs?.length" name="deliveries" :title="t('workflow.deliveries')">
              <vxe-table :column-config="{ resizable: true }"  :data="detail.jobs"
                 border="inner"><vxe-column
                  field="capability"
                  :title="t('workflow.capability')"
                /><vxe-column
                  field="state"
                  :title="t('workflow.state')"
                /><vxe-column
                  field="attempts"
                  :title="t('workflow.attempts')"
                /><vxe-column
                  field="error_code"
                  :title="t('workflow.errorCode')"
                /><vxe-column :title="t('workflow.operations')"
                  ><template #default="{ row }"
                    ><el-button
                      v-if="['MANUAL', 'TIMEOUT'].includes(row.state)"
                      link
                      v-operation="'WorkflowJob.retry'" @click="openRecovery('retry', row.id)"
                      >{{ t("workflow.retry") }}</el-button
                    ></template
                  ></vxe-column
                ></vxe-table
              >
          </el-collapse-item>
        </el-collapse>
        <section v-if="detail.instance.audit" class="master-data-detail">
          <el-card class="detail-system" shadow="never">
            <h3 class="detail-section-title">{{ t("partner.system") }}</h3>
            <RecordAuditDetails :audit="detail.instance.audit" inline />
          </el-card>
        </section>
      </div>
    </ManagedDialog>
    <ManagedDialog
      v-model="historyDescriptionFullscreen"
      :title="historyDescriptionDialogTitle"
      width="min(1100px, calc(100vw - 32px))"
      default-maximized
    >
      <div v-if="historyHasDescription" class="approval-history-description is-fullscreen">
        <ApprovalSummaryDescription
          :description="detail!.approvalSummary.description"
          :markdown="detail!.approvalSummary.markdown"
        />
      </div>
    </ManagedDialog>
    <ManagedDialog
      v-model="recovery"
      :title="t('workflow.' + recoveryKind)"
      width="min(600px, calc(100vw - 32px))"
      :busy="busy"
      ><FloatingError
        v-if="error"
        :title="error" scope="error"
        type="error"
        :closable="false"
      /><el-form class="business-border-label-form" label-position="top" @submit.prevent="recover"
        ><el-form-item
          v-if="recoveryKind === 'reassign'"
          :label="t('workflow.actor')"
          required
          ><el-input v-model="actor" /></el-form-item
        ><el-form-item :label="t('workflow.reason')" required
          ><el-input v-model="reason" type="textarea" maxlength="500"
        /></el-form-item>
        <div class="actions">
          <el-button
            type="primary"
            v-operation="recoveryKind === 'withdraw' ? 'WorkflowInstance.withdraw' : recoveryKind === 'disable' ? 'WorkflowDefinition.disable' : recoveryKind === 'reassign' ? 'WorkflowTask.reassign' : 'WorkflowJob.retry'" native-type="submit"
            :disabled="!reason.trim()"
            :loading="busy"
            >{{ t("workflow." + recoveryKind) }}</el-button
          >
        </div></el-form
      ></ManagedDialog
    >
  </div>
</template>
<style scoped>

.approval-task {
  display: grid;
  gap: var(--app-section-gap, 8px);
  color: var(--el-text-color-primary);
}
.approval-task > section {
  display: grid;
  gap: var(--app-section-gap, 8px);
  min-inline-size: 0;
}
.approval-task > section + section {
  padding-block-start: var(--app-content-padding, 8px);
  border-block-start: 1px solid var(--el-border-color-lighter);
}
.approval-task-heading,
.approval-task-section-heading,
.approval-task-meta,
.approval-task-meta > div {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.approval-task-heading {
  white-space: normal;
  overflow-wrap: anywhere;
}
.approval-task-section-heading {
  justify-content: space-between;
}
.approval-task-section-heading svg {
  margin-inline-start: 6px;
}
.approval-task h3 {
  margin: 0;
  padding-inline-start: 8px;
  border-inline-start: 3px solid var(--el-color-primary);
  font-size: var(--el-font-size-medium);
  font-weight: 600;
}
.approval-task-description,
.approval-task-node {
  padding: var(--app-content-padding, 8px);
  border-radius: var(--app-card-radius, 8px);
  overflow-wrap: anywhere;
}
.approval-task-description {
  background: var(--el-fill-color-light);
}
.approval-task-description > p,
.approval-task-meta,
.approval-task-meta dd {
  margin: 0;
}
.approval-task-meta dd {
  min-inline-size: 0;
  overflow-wrap: anywhere;
}
.approval-task-meta dt,
.approval-task-node-meta {
  color: var(--el-text-color-secondary);
}
.approval-task-timeline {
  margin: 0;
  padding-block-start: var(--app-content-padding, 8px);
  padding-inline-start: 8px;
}
.approval-task-timeline :deep(.el-timeline-item__wrapper) {
  top: 0;
}
.approval-task-timeline :deep(.el-timeline-item:last-child) {
  padding-block-end: 0;
}
.approval-task-dot {
  display: grid;
  place-items: center;
  inline-size: 18px;
  block-size: 18px;
  margin-inline-start: -4px;
  border-radius: 50%;
  color: var(--el-text-color-secondary);
  background: var(--el-bg-color);
  box-shadow: 0 0 0 3px var(--el-bg-color);
}
.approval-task-dot.is-complete {
  color: var(--el-color-white);
  background: var(--el-color-success);
}
.approval-task-dot.is-current {
  background: var(--el-color-primary);
}
.approval-task-node.is-current {
  background: var(--el-color-primary-light-9);
}
.approval-task-form > :last-child {
  margin-block-end: 0;
}
.approval-task-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}
.approval-task-actions > .el-button {
  min-inline-size: 88px;
  margin: 0;
}
@media (max-width: 760px) {
  .approval-task-actions > .el-button,
  .approval-task-section-heading > .el-button {
    min-block-size: 44px;
  }
}

.approval-history {
  display: grid;
  gap: var(--app-section-gap, 8px);
  min-inline-size: 0;
}
.approval-history-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 16px;
  padding-block-end: 12px;
  border-block-end: 1px solid var(--el-border-color-lighter);
}
.approval-history-heading,
.approval-history-title,
.approval-history-tag,
.approval-history-section-header,
.approval-history-section-tools {
  display: flex;
  align-items: center;
}
.approval-history-heading {
  flex: 1 1 320px;
  min-inline-size: 0;
  gap: 12px;
}
.approval-history-title {
  flex-wrap: wrap;
  gap: 8px;
}
.approval-history-tag {
  gap: 4px;
}
.approval-history-document {
  display: grid;
  flex: 0 0 40px;
  height: 40px;
  place-items: center;
  border-radius: var(--app-card-radius, 8px);
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}
.approval-history-identity {
  display: grid;
  gap: 4px;
  min-inline-size: 0;
}
.approval-history-title h3,
.approval-history-section h3 {
  margin: 0;
  color: var(--el-text-color-primary);
  font-weight: 600;
}
.approval-history-title h3 {
  font-size: 16px;
  line-height: 1.4;
  overflow-wrap: anywhere;
}
.approval-history-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 0;
  margin: 0;
  font-size: var(--el-font-size-small);
  line-height: 1.4;
}
.approval-history-meta > div {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  min-inline-size: 0;
}
.approval-history-meta > div + div {
  margin-inline-start: 10px;
  padding-inline-start: 10px;
  border-inline-start: 1px solid var(--el-border-color);
}
.approval-history-meta dt {
  color: var(--el-text-color-secondary);
}
.approval-history-meta dd {
  margin: 0;
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
}
.approval-history-object-id {
  font-variant-numeric: tabular-nums;
}
.approval-history-object-id:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
  border-radius: var(--el-border-radius-small);
}
.approval-history-header-actions {
  display: flex;
  flex: none;
  align-items: center;
}
.approval-history-link-icon {
  margin-inline-start: 6px;
}
.approval-history-section {
  display: grid;
  min-inline-size: 0;
  gap: var(--app-section-gap, 8px);
}
.approval-history-section-header {
  justify-content: space-between;
  gap: 8px;
}
.approval-history-section-tools {
  gap: 2px;
}
.approval-history-tool-btn.el-button {
  width: 28px;
  height: 28px;
  margin: 0;
  padding: 0;
  color: var(--el-text-color-secondary);
}
.approval-history-tool-btn.el-button:hover,
.approval-history-tool-btn.el-button:focus-visible {
  color: var(--el-text-color-primary);
}
.approval-history-section h3 {
  padding-inline-start: 8px;
  border-inline-start: 3px solid var(--el-color-primary);
  font-size: 15px;
  line-height: 1.3;
}
.approval-history-description {
  min-inline-size: 0;
  padding: 16px 20px;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--app-card-radius, 8px);
  background: var(--el-bg-color);
}
.approval-history-description.is-fullscreen {
  padding: 20px 24px;
}
.approval-history-steps {
  overflow-x: auto;
  padding: 4px 0;
}
.approval-history-steps :deep(.el-step) {
  box-sizing: border-box;
  display: flex;
  min-inline-size: 164px;
  padding-inline-end: 24px;
}
.approval-history-steps :deep(.el-step:last-child) {
  padding-inline-end: 0;
}
.approval-history-steps :deep(.el-step__head) {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  z-index: 1;
  pointer-events: none;
}
.approval-history-steps :deep(.el-step__line) {
  top: 50%;
  left: auto;
  right: 0;
  width: 24px;
  transform: translateY(-50%);
}
.approval-history-steps :deep(.el-step__main) {
  display: flex;
  flex: 1;
  flex-direction: column;
  justify-content: center;
  min-inline-size: 0;
  min-block-size: 56px;
  margin-inline-start: 12px;
  padding: 8px 12px 8px 24px;
  overflow-wrap: anywhere;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--app-card-radius, 8px);
  background: var(--el-fill-color-lighter);
}
.approval-history-steps :deep(.el-step__icon.is-icon) {
  width: 24px;
  height: 24px;
  border: 2px solid currentColor;
  border-radius: 50%;
  background: var(--el-bg-color);
}
.approval-history-step-dot {
  inline-size: 8px;
  block-size: 8px;
  border-radius: 50%;
  background: currentColor;
}
.approval-history-steps :deep(.el-step__head.is-process),
.approval-history-steps :deep(.el-step__title.is-process) {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}
.approval-history-steps :deep(.el-step__head.is-process + .el-step__main) {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
.approval-history-steps :deep(.el-step__head.is-error),
.approval-history-steps :deep(.el-step__title.is-error) {
  color: var(--el-color-danger);
  border-color: var(--el-color-danger);
}
.approval-history-steps :deep(.el-step__head.is-error + .el-step__main) {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}
.approval-history-steps :deep(.el-step__head.is-success .el-step__line) {
  background-color: var(--el-color-success);
}
.approval-history-steps :deep(.el-step__title.is-wait),
.approval-history-steps :deep(.el-step__description.is-wait) {
  color: var(--el-text-color-secondary);
}
.approval-history-table {
  min-inline-size: 0;
  overflow: hidden;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-card-radius, 8px);
}
.approval-history-table :deep(.approval-history-pending) {
  --vxe-ui-table-row-background-color: var(--el-color-primary-light-9);
  background-color: var(--el-color-primary-light-9);
}
@media (max-width: 760px) {
  .approval-history-header {
    align-items: flex-start;
  }
  .approval-history-header-actions {
    width: 100%;
    justify-content: flex-end;
  }
  .approval-history-header-actions > .el-button,
  .approval-history-tool-btn.el-button {
    min-inline-size: 44px;
    min-block-size: 44px;
  }
  .approval-history-description {
    padding: 12px;
  }
}
/* 本地查询不绑定写操作权限；输入宽度随视口变化，保留右侧查询与重置区域。 */
.workflow-query-field :deep(.el-input) { width: clamp(220px, 32vw, 460px); }
@media (max-width: 600px) {
  .workflow-query-field { width: 100%; }
  .workflow-query-field :deep(.el-form-item__content), .workflow-query-field :deep(.el-input) { width: 100%; min-width: 0; }
}

/* 工作区与契约详情使用统一垂直节奏，避免表格、提示及摘要贴连；不覆盖公共容器边界。 */
.contract-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}
/* 中间容器必须传递工作区剩余高度，否则公共表体的 flex 零基准会将列表压为 0。 */
.workflow-data { display:flex; flex-direction:column; flex:1 1 0; min-height:0; min-width:0; gap:var(--app-section-gap,12px); }
.approval-workbench {
  container: approval-workbench / inline-size;
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
}
.approval-summary {
  display: grid;
  width: 100%;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--app-section-gap, 8px);
}
.approval-summary .approval-summary-card {
  min-width: 0;
  min-height: 64px;
  justify-content: flex-start;
  margin: 0;
  padding: var(--app-content-padding, 8px);
  border-radius: var(--app-card-radius, 8px);
}
.approval-summary-card :deep(> span) {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.approval-summary-card[aria-pressed="true"] {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-5);
}
.approval-summary-icon {
  display: grid;
  place-items: center;
  flex: none;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.approval-summary-card[data-tone="success"] .approval-summary-icon {
  color: var(--el-color-success);
  background: var(--el-color-success-light-9);
}
.approval-summary-card[data-tone="danger"] .approval-summary-icon {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}
.approval-summary-copy {
  display: grid;
  flex: 1;
  min-width: 0;
  gap: 4px;
  text-align: start;
  white-space: normal;
}
.approval-summary-copy strong {
  font-size: var(--el-font-size-large);
  color: var(--el-text-color-primary);
}
.approval-table {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
}
.workflow-workspace-layout {
  display: flex;
  flex-direction: row;
  flex: 1 1 0;
  min-height: 0;
  min-width: 0;
  gap: var(--app-section-gap, 8px);
}
.workflow-workspace-layout.is-approval-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) clamp(216px, 24%, 320px);
  grid-template-rows: minmax(0, 1fr);
}
.workflow-main,
.workflow-main > .workflow-workspace {
  display: flex;
  flex-direction: column;
  flex: 1 1 0;
  min-height: 0;
  min-width: 0;
}
.workflow-main {
  gap: var(--app-section-gap, 8px);
}
.approval-overview {
  flex: none;
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
  padding: var(--app-content-padding, 8px);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-card-radius, 8px);
  background: color-mix(in srgb, var(--el-bg-color) 96%, var(--el-color-primary) 4%);
}
.approval-banner {
  flex: none;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.approval-banner > svg {
  color: var(--el-color-primary);
}
.approval-banner h1,
.approval-banner p {
  margin: 0;
}
.approval-banner h1 {
  font-size: var(--el-font-size-large);
}
.approval-banner p {
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
}
.approval-sidebar {
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
  min-width: 0;
  min-height: 0;
  overflow: auto;
}
.approval-sidebar > .el-card {
  flex: none;
}
/* 双栏时由公告卡承接剩余高度；内容较多时侧栏独立滚动。 */
@media (min-width: 1101px) {
  .approval-sidebar > .approval-announcements {
    flex: 1 0 auto;
  }
}
.approval-launches {
  display: grid;
  justify-items: start;
  gap: var(--app-section-gap, 8px);
}
.approval-notices {
  margin: 0;
  padding-inline-start: 1.25em;
  color: var(--el-text-color-regular);
}
.approval-sidebar :deep(.el-card__header),
.approval-sidebar :deep(.el-card__body) {
  padding: var(--app-content-padding, 8px);
}
.approval-filter :deep(.el-form) {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--app-section-gap, 8px);
}
.approval-filter :deep(.el-form-item),
.approval-filter .management-filter-actions {
  margin: 0;
}
.workflow-object-type {
  width: 148px;
}
.approval-outcomes-body {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: var(--app-section-gap, 8px);
}
.approval-outcomes-body ul {
  flex: 1 1 104px;
  min-width: 0;
  display: grid;
  gap: 6px;
  list-style: none;
  margin: 0;
  padding: 0;
}
.approval-outcomes-body li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 6px;
}
.approval-outcome-ring {
  display: grid;
  place-items: center;
  flex: none;
  width: 72px;
  height: 72px;
  border-radius: 50%;
  background: var(--el-fill-color-light);
}
.approval-outcome-ring strong {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: var(--el-bg-color);
  font-size: var(--el-font-size-large);
}
.approval-outcome-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--el-color-info);
}
.approval-outcome-dot[data-tone="success"] { background: var(--el-color-success); }
.approval-outcome-dot[data-tone="danger"] { background: var(--el-color-danger); }
.approval-outcome-dot[data-tone="primary"] { background: var(--el-color-primary); }
.approval-outcome-dot[data-tone="warning"] { background: var(--el-color-warning); }
.workflow-pagination {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: var(--app-section-gap, 8px);
  width: 100%;
}
.workflow-selection {
  margin-inline-end: auto;
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
}
.approval-calendar {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 4px;
  margin-bottom: var(--app-section-gap, 8px);
}
.approval-calendar .approval-calendar-day {
  position: relative;
  min-width: 0;
  min-height: 44px;
  padding: 4px 0;
  margin: 0;
}
.approval-calendar-day :deep(> span) {
  display: grid;
  gap: 3px;
}
.approval-calendar-day[aria-pressed="true"] {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.approval-calendar-dot {
  position: absolute;
  bottom: 3px;
  inset-inline-end: 4px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--el-color-primary);
}
.approval-deadline-empty {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
}
.approval-deadline-heading {
  display: flex;
  align-items: center;
  gap: 6px;
}
.approval-deadline-heading svg {
  color: var(--el-color-primary);
}
.approval-deadlines ul {
  display: grid;
  gap: var(--app-section-gap, 8px);
  list-style: none;
  padding: 0;
  margin: 0;
}
.approval-deadlines li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: baseline;
  gap: 6px;
  overflow-wrap: anywhere;
}
.approval-deadlines time {
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
  font-variant-numeric: tabular-nums;
  text-align: end;
}
.approval-deadlines time.is-overdue {
  color: var(--el-color-danger);
}
@media (max-width: 1100px) {
  .workflow-workspace-layout.is-approval-layout {
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: max-content max-content;
    align-content: start;
    overflow: auto;
  }
  .is-approval-layout .workflow-main > .workflow-workspace {
    flex: none;
  }
  .is-approval-layout .workflow-workspace :deep(.business-workspace__data) {
    flex: none;
    min-height: calc(240px + 2 * var(--app-content-padding, 8px));
  }
  .is-approval-layout .approval-table {
    min-height: 240px;
  }
}
@container approval-workbench (max-width: 680px) {
  .approval-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
/* 长说明按可用宽度换行，避免表格容器随不可断行文本向右撑开。 */
.contract-source-hint :deep(.el-alert__content) {
  min-width: 0;
}
.contract-source-hint :deep(.el-alert__description) {
  margin: 0;
  white-space: normal;
  overflow-wrap: anywhere;
}
.contract-detail > p {
  margin: 0;
  overflow-wrap: anywhere;
}
.actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 16px;
}
@media (max-width: 600px) {
  .actions {
    flex-wrap: wrap;
  }
  .actions .el-button {
    min-height: 44px;
  }
}
</style>
