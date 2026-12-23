<script setup lang="ts">
import { setErrorFeedback } from "@appnexus/ui";
import { FloatingError } from "@appnexus/ui";
import { InfoHint } from "@appnexus/ui";
import { computed, ref, watch, onMounted, onBeforeUnmount } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox } from "element-plus";
import { onBeforeRouteLeave, useRoute, useRouter } from "vue-router";
import { businessModel, businessContractIssues } from './businessConfiguration';
import { AppIcon } from "@appnexus/icons";
import { workflowNodeIcons } from "./nodeIcons";
import { localizedText, ManagedDialog, PageHeader } from "@appnexus/ui";
import { layoutGraph, WORKFLOW_NODE_WIDTH, WORKFLOW_NODE_HEIGHT } from "./layout";
import { connectionError } from "./graphEditing";
import { canonicalWorkflowModel, resolveDesignerStatus } from "./publishState";
import {
  allowedSummaryVariables,
  findUnknownSummaryVariables,
  renderApprovalSummaryPreview,
} from "./approvalSummaryTemplate";
import ApprovalSummaryDescription from "./ApprovalSummaryDescription.vue";
import WorkflowCanvas from "./WorkflowCanvas.vue";
import BusinessWorkflowConfiguration from "./BusinessWorkflowConfiguration.vue";
import {
  emptyModel,
  newNode,
  type Definition,
  type OutdatedWorkflowBinding,
  type WorkflowModel,
  type WorkflowApi,
  type Capability,
  type Kind,
  type BusinessConfiguration,
} from "./index";
/** 视口级流程设计器：保存、发布及离开前的草稿确认由当前编辑会话负责。 */
const props = defineProps<{
  definition?: Definition;
  api: WorkflowApi;
  businesses: Capability[];
  canEdit: boolean;
  canPublish: boolean;
  errorText: (e: unknown) => string;
}>();
const emit = defineEmits<{ saved: []; close: [] }>();
const { t, locale } = useI18n();
const route=useRoute();
const router=useRouter();
const catalog = ref<BusinessConfiguration>();
const configurationLoading = ref(false);
const view = ref(props.definition ? "advanced" : "business");
const currentDocument = computed(() =>
  catalog.value?.documents.find(d => d.capability === model.value.entryCapability),
);
const currentProfile = computed(() => currentDocument.value?.profile);
const summarySettingsOpen = ref(false);
const summaryFocusField = ref<"title" | "description">("description");
const summaryVariables = { id: "{{objectId}}", type: "{{objectType}}" };
const summaryAllowedVariables = computed(() =>
  allowedSummaryVariables(
    currentDocument.value?.profile.objectType === model.value.objectType
      ? currentDocument.value?.summaryFields
      : undefined,
  ),
);
const unknownSummaryVariables = computed(() =>
  findUnknownSummaryVariables(model.value.approvalSummary, summaryAllowedVariables.value),
);
const summaryPreview = computed(() =>
  renderApprovalSummaryPreview(model.value.approvalSummary, {
    objectType: model.value.objectType,
  }),
);
const outdatedBindings = ref<OutdatedWorkflowBinding[]>([]);

/** 点击可用变量标签后，将占位符插入当前聚焦的审批摘要字段（默认正文）。 */
function insertSummaryVariable(variable: string) {
  if (!props.canEdit || busy.value || model.value.mode !== "APPROVAL") return;
  const token = `{{${variable}}}`;
  const target = summaryFocusField.value;
  const current = model.value.approvalSummary?.[target] ?? "";
  updateApprovalSummary(target, current + token);
}

/** 核对目标业务对象是否存在仍锁定旧流程版本的配置绑定；无业务配置读取权时静默返回空。 */
async function refreshOutdatedBindings() {
  const objectType = model.value.objectType?.trim();
  if (!props.api.outdatedBindings || !objectType || publishedVersion.value <= 1) {
    outdatedBindings.value = [];
    return;
  }
  try {
    outdatedBindings.value = await props.api.outdatedBindings(
      objectType,
      id.value,
      publishedVersion.value,
    );
  } catch {
    outdatedBindings.value = [];
  }
}

/** 跳转至业务配置工作台并直达当前业务对象的流程绑定页签，提醒管理员升级并发布新版本。 */
async function openBusinessConfigurationUpgrade() {
  const objectType = model.value.objectType?.trim();
  if (!objectType) return;
  if (!(await confirmLeave())) return;
  await router.push({
    path: "/business-objects/workbench",
    query: {
      object: objectType,
      tab: "configure",
      definitionId: id.value,
      targetVersion: String(publishedVersion.value),
    },
  });
}

/** 两种视图共用流程草稿，清空两个字段即恢复工作台默认展示。 */
function updateApprovalSummary(field: "title" | "description", value: string) {
  const summary = { ...model.value.approvalSummary, [field]: value };
  model.value.approvalSummary = summary.title || summary.description || summary.markdown ? summary : null;
}
/** 设计期间持续检查业务契约，前端提示与发布预检共享同一来源。 */
const contractIssues = computed(() => businessContractIssues(model.value, currentProfile.value));
/** 目录加载失败保留原草稿；业务配置不在前端伪造单据或选人数据。 */
async function loadConfiguration() {
  configurationLoading.value = true;
  try {
    catalog.value = await props.api.configuration();
    if(!props.definition&&typeof route.query.objectType==='string'&&typeof route.query.entryCapability==='string'){
      const entry=catalog.value.documents.find(d=>d.profile.objectType===route.query.objectType&&d.capability===route.query.entryCapability);
      if(entry)model.value=businessModel(entry.capability,entry.profile,{title:localizedText(locale.value,entry.profile.nameZh,entry.profile.nameEn),start:t('workflow.kinds.START'),review:t('workflow.kinds.REVIEW'),end:t('workflow.kinds.END')});
    }
    if (
      (model.value.entryCapability &&
        !catalog.value.documents.some(
          (d) => d.capability === model.value.entryCapability,
        )) ||
      model.value.mode === "BUSINESS" ||
      model.value.nodes.some((n) =>
        ["ACTION", "WAIT", "HANDLE", "FORK", "JOIN"].includes(n.kind),
      )
    )
      view.value = "advanced";
  } catch (e) {
    await setErrorFeedback(error, props.errorText(e));
  } finally {
    configurationLoading.value = false;
  }
}
onMounted(() => {
  void loadConfiguration();
  void loadPublishedSnapshot();
  void refreshOutdatedBindings();
});
const model = ref<WorkflowModel>(
  props.definition ? JSON.parse(props.definition.model) : emptyModel(),
);
const previewOpen = ref(false),
  sample = ref<Record<string, string>>({}),
  trace = ref<string[]>([]);
const id = ref(props.definition?.id || crypto.randomUUID()),
  revision = ref(props.definition?.revision ?? -1),
  publishedVersion = ref(props.definition?.published ?? 0),
  publishedSnapshot = ref<string | null>(null),
  draftSavedAfterPublish = ref(false),
  selected = ref(model.value.nodes.find(node => node.kind !== "START" && node.kind !== "END")?.id ?? model.value.nodes[0]?.id ?? ""),
  busy = ref(false),
  error = ref(""),
  validation = ref<string[] | null>(null),
  versions = ref<any[]>([]),
  history = ref(false),
  kind = ref<Kind>("REVIEW");
const node = computed(() =>
  model.value.nodes.find((n) => n.id === selected.value),
);
const capability = computed(() =>
  props.businesses.find((c) => c.key === node.value?.capability),
);
const fields = computed(() => [
  ...new Set([
    ...props.businesses.flatMap((b) => b.outputs),
    ...model.value.nodes
      .filter((n) => n.kind === "REVIEW")
      .map((n) => n.id + "_decision"),
  ]),
]);
const inspector = ref(selected.value ? "node" : "flow"),
  paletteQuery = ref(""),
  zoom = ref(1);
const overview = computed(() => layoutGraph(model.value));
const canvasViewport = ref<HTMLElement>();

const showGrid = ref(true);
const canvasMode = ref<"select" | "pan">("select");
const panOffset = ref({ x: 0, y: 0 });
const panning = ref(false);
let panOrigin: { pointerId: number; x: number; y: number; offset: typeof panOffset.value } | undefined;

/** 平移工具移动画布视图，即使没有滚动条也可拖动；偏移量使用屏幕像素，不写入节点坐标。 */
function startPan(event: PointerEvent) {
  const viewport = canvasViewport.value;
  if (canvasMode.value !== "pan" || !viewport || !event.isPrimary || event.button !== 0) return;
  event.preventDefault();
  viewport.setPointerCapture(event.pointerId);
  panOrigin = { pointerId: event.pointerId, x: event.clientX, y: event.clientY, offset: panOffset.value };
  panning.value = true;
}

function movePan(event: PointerEvent) {
  if (panOrigin?.pointerId !== event.pointerId) return;
  panOffset.value = {
    x: panOrigin.offset.x + event.clientX - panOrigin.x,
    y: panOrigin.offset.y + event.clientY - panOrigin.y,
  };
}

function stopPan(event: PointerEvent) {
  if (panOrigin?.pointerId !== event.pointerId) return;
  panOrigin = undefined;
  panning.value = false;
}

/** 将真实流程边界缩放至当前画布视口，遵守现有缩放下限并重置滚动起点。 */
function fitCanvas() {
  const viewport = canvasViewport.value;
  if (!viewport) return;
  const style = getComputedStyle(viewport);
  const availableWidth = viewport.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
  const availableHeight = viewport.clientHeight - parseFloat(style.paddingTop) - parseFloat(style.paddingBottom);
  zoom.value = Math.max(0.5, Math.min(1, availableWidth / overview.value.width, availableHeight / overview.value.height));
  panOffset.value = { x: 0, y: 0 };
  viewport.scrollTo({ top: 0, left: 0 });
}
watch(view, value => { if (value === "advanced") fitCanvas(); }, { flush: "post" });
const baseline = ref(JSON.stringify(model.value));
const dirty = computed(() => JSON.stringify(model.value) !== baseline.value);
/** 当前草稿是否领先于已发布版本：未发布过、与最新已发布快照不同，或在无快照时刚保存过草稿均视为待发布。 */
const hasUnpublishedChanges = computed(() => {
  if (revision.value < 0) return false;
  if (publishedVersion.value <= 0) return true;
  const current = canonicalWorkflowModel(model.value);
  if (publishedSnapshot.value !== null && current !== null) {
    return current !== publishedSnapshot.value;
  }
  return draftSavedAfterPublish.value;
});
const designerStatus = computed(() =>
  resolveDesignerStatus({
    dirty: dirty.value,
    revision: revision.value,
    publishedVersion: publishedVersion.value,
    hasUnpublishedChanges: hasUnpublishedChanges.value,
  }),
);
const designerStatusLabel = computed(() => {
  switch (designerStatus.value.kind) {
    case "unsaved":
      return t("workflow.unsaved");
    case "newDraft":
      return t("workflow.newDraft");
    case "unpublishedDraft":
      return t("workflow.unpublishedDraft");
    case "unpublishedChanges":
      return t("workflow.unpublishedChanges");
    case "published":
      return t("workflow.publishedState", { version: publishedVersion.value });
    default:
      return t("workflow.savedState");
  }
});
/** 加载最新已发布版本快照，用于识别“草稿已保存但尚未发布”的差异；无版本读取权限时静默跳过。 */
async function loadPublishedSnapshot() {
  if (revision.value < 0 || publishedVersion.value <= 0) return;
  try {
    const list = await props.api.versions(id.value);
    const latest = list.find((item) => Number(item.version) === publishedVersion.value) ?? list[0];
    if (latest?.model) {
      publishedSnapshot.value = canonicalWorkflowModel(String(latest.model));
      draftSavedAfterPublish.value = false;
    }
  } catch {
    // 缺少历史版本读权限或瞬时网络异常时保留保守状态，不阻断设计器加载。
  }
}
/** 节点库只分组展示已有类型，排序和筛选不改变流程节点模型。 */
const nodeGroups = [
  { label: "humanNodes", kinds: ["REVIEW", "HANDLE"] },
  { label: "automaticNodes", kinds: ["ACTION", "WAIT", "CHOICE", "MERGE", "FORK", "JOIN"] },
  { label: "controlNodes", kinds: ["START", "END"] },
] satisfies { label: string; kinds: Kind[] }[];
const expandedPaletteGroups = ref(nodeGroups.map(group => group.label));
const expandedFlowSections = ref(["basic", "routing", "copies"]);

/** 开始搜索时展开节点类型组，清空搜索后保留用户当前的折叠状态。 */
watch(() => Boolean(paletteQuery.value.trim()), searching => {
  if (searching) expandedPaletteGroups.value = nodeGroups.map(group => group.label);
});
const paletteGroups = computed(() => nodeGroups.map(({ label, kinds }) => ({
  label,
  kinds: kinds.filter(kind => t("workflow.kinds." + kind).toLowerCase()
    .includes(paletteQuery.value.trim().toLowerCase())),
})).filter(group => group.kinds.length));
const noticesOpen = ref(false);
const unsupportedDocument = computed(() => Boolean(
  catalog.value && model.value.entryCapability && !catalog.value.documents.some(
    document => document.capability === model.value.entryCapability
      && document.profile.objectType === model.value.objectType
      && document.profile.purpose === model.value.purpose,
  ),
));
const hasNotices = computed(() => validation.value !== null || contractIssues.value.length > 0 || unsupportedDocument.value);
const noticeTitle = computed(() =>
  validation.value !== null
    ? t(validation.value.length ? "workflow.validationFailed" : "workflow.validationPassed")
    : t(unsupportedDocument.value ? "businessWorkflow.unsupportedDocument" : "businessWorkflow.requiredContractHint"),
);
watch(validation, result => {
  if (result === null) return;
  if (result.length > 0 || contractIssues.value.length > 0 || unsupportedDocument.value) {
    noticesOpen.value = true;
    return;
  }
  noticesOpen.value = false;
  ElMessage.success(t("workflow.validationPassed"));
});
watch(hasNotices, present => {
  if (!present) noticesOpen.value = false;
  else if (contractIssues.value.length > 0 || unsupportedDocument.value || (validation.value && validation.value.length > 0)) {
    noticesOpen.value = true;
  }
});

/** 从校验浮层定位到节点或流程配置，关闭浮层后编辑区域保持原有布局。 */
function locateValidationIssue(issue: string) {
  const nodeId = issue.split(":")[1];
  view.value = "advanced";
  if (model.value.nodes.some(node => node.id === nodeId)) selectNode(nodeId);
  else inspector.value = "flow";
  noticesOpen.value = false;
}
const selectedName = computed(
  () => node.value?.name || t("workflow.selectNode"),
);
const kinds: Kind[] = [
  "START",
  "END",
  "REVIEW",
  "HANDLE",
  "ACTION",
  "WAIT",
  "CHOICE",
  "MERGE",
  "FORK",
  "JOIN",
];
function add(value: Kind = kind.value, position?: { x: number; y: number }) {
  if (!props.canEdit || busy.value || model.value.nodes.length >= 100) return;
  kind.value = value;
  const id = "node_" + crypto.randomUUID().slice(0, 8);
  if (value === "START" && model.value.nodes.some((n) => n.kind === "START"))
    return;
  freezePositions();
  const added = newNode(id, kind.value);
  added.name = t("workflow.kinds." + value);
  if (position) added.position = position;
  model.value.nodes.push(added);
  selected.value = id;
  inspector.value = "node";
  validation.value = null;
}
function remove() {
  if (!props.canEdit || busy.value) return;
  const id = selected.value;
  model.value.nodes = model.value.nodes.filter((n) => n.id !== id);
  model.value.edges = model.value.edges.filter(
    (e) => e.from !== id && e.to !== id,
  );
  selected.value = model.value.nodes[0]?.id || "";
  validation.value = null;
}
async function run(action: () => Promise<unknown>) {
  if (busy.value) return;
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
async function preview() {
  await run(async () => {
    trace.value = await props.api.preview(model.value, sample.value);
  });
}
async function save() {
  let saved = false;
  await run(async () => {
    const result = await props.api.save(id.value, revision.value, model.value);
    revision.value = result.revision;
    baseline.value = JSON.stringify(model.value);
    if (publishedSnapshot.value === null) draftSavedAfterPublish.value = true;
    emit("saved");
    saved = true;
  });
  if (saved) {
    ElMessage.success(t(hasUnpublishedChanges.value ? "workflow.draftSavedPublishHint" : "workflow.saved"));
  }
}
/** 审批摘要弹框内直接保存当前流程草稿，沿用既有乐观锁与保存权限；失败时保留弹框及输入。 */
async function saveSummary() {
  let saved = false;
  await run(async () => {
    const result = await props.api.save(id.value, revision.value, model.value);
    revision.value = result.revision;
    baseline.value = JSON.stringify(model.value);
    if (publishedSnapshot.value === null) draftSavedAfterPublish.value = true;
    emit("saved");
    saved = true;
  });
  if (saved) {
    ElMessage.success(t(hasUnpublishedChanges.value ? "workflow.draftSavedPublishHint" : "workflow.saved"));
    summarySettingsOpen.value = false;
  }
}
async function validate() {
  await run(async () => {
    validation.value = [...new Set([...contractIssues.value, ...await props.api.validate(model.value)])];
  });
}
async function publish(): Promise<boolean> {
  let publishedResult: { version: number; revision: number } | undefined;
  await run(async () => {
    // 在保存与发布之前展示全部错误；后端发布事务仍重验，防止绕过或契约并发变化。
    validation.value = [...new Set([...contractIssues.value, ...await props.api.validate(model.value)])];
    if (validation.value.length) return;
    const saved = await props.api.save(id.value, revision.value, model.value);
    revision.value = saved.revision;
    baseline.value = JSON.stringify(model.value);
    const result = await props.api.publish(id.value, revision.value);
    revision.value = result.revision;
    publishedVersion.value = result.version;
    publishedSnapshot.value = canonicalWorkflowModel(model.value);
    draftSavedAfterPublish.value = false;
    baseline.value = JSON.stringify(model.value);
    emit("saved");
    publishedResult = result;
  });
  if (publishedResult) {
    ElMessage.success(t("workflow.publishedNotice", { version: publishedResult.version }));
    void refreshOutdatedBindings();
    return true;
  }
  return false;
}
/** 审批摘要弹框内保存并发布；发布成功或出现校验问题需在页头查看明细时关闭弹框，请求报错时保留弹框。 */
async function publishSummary() {
  const published = await publish();
  if (published || (validation.value && validation.value.length > 0)) {
    summarySettingsOpen.value = false;
  }
}
async function showVersions() {
  await run(async () => {
    versions.value = await props.api.versions(id.value);
    history.value = true;
  });
}
function changeCapability() {
  if (node.value) {
    node.value.input = {};
    node.value.required = [];
  }
}

/** 最近30次编辑保留在内存，涵盖节点、连接及属性，不写入浏览器持久存储。 */
const undoStack = ref<string[]>([]),
  redoStack = ref<string[]>([]);
const lastSnapshot = ref(JSON.stringify(model.value));
function restore(source: string[], target: string[]) {
  if (!props.canEdit || busy.value || !source.length) return;
  selectedEdge.value = -1;
  target.push(JSON.stringify(model.value));
  model.value = JSON.parse(source.pop()!);
  lastSnapshot.value = JSON.stringify(model.value);
  if (!model.value.nodes.some((n) => n.id === selected.value))
    selected.value = model.value.nodes[0]?.id || "";
  validation.value = null;
}
const selectedEdge = ref(-1);
/** 首次手动排布冻结其他节点当前位置，避免修改连接后其余节点跳动。 */
function freezePositions() {
  const layout = layoutGraph(model.value);
  for (const node of model.value.nodes)
    if (!node.position) node.position = { ...layout.positions[node.id] };
}
function moveNode(id: string, position: { x: number; y: number }) {
  if (!props.canEdit || busy.value) return;
  freezePositions();
  const n = model.value.nodes.find((n) => n.id === id);
  if (n) n.position = position;
}
function wireNodes(from: string, to: string) {
  if (!props.canEdit || busy.value) return;
  const issue = connectionError(model.value, from, to);
  if (issue) {
    ElMessage.warning(t("workflow.codes." + issue));
    return;
  }
  freezePositions();
  model.value.edges.push({
    from,
    to,
    field: null,
    value: null,
    defaultEdge: false,
  });
  selectedEdge.value = model.value.edges.length - 1;
  inspector.value = "connections";
}
/** 指针方式支持鼠标和触摸拖入；松手目标必须位于当前画布，不能把页面坐标直接写入模型。 */
const palettePointer = ref<{
  kind: Kind;
  x: number;
  y: number;
  startX: number;
  startY: number;
} | null>(null);
function paletteBegin(event: PointerEvent, value: Kind) {
  if (!props.canEdit || busy.value || event.button !== 0) return;
  event.preventDefault();
  palettePointer.value = {
    kind: value,
    x: event.clientX,
    y: event.clientY,
    startX: event.clientX,
    startY: event.clientY,
  };
  window.addEventListener("pointermove", paletteMove);
  window.addEventListener("pointerup", paletteEnd);
  window.addEventListener("pointercancel", paletteCancel);
}
function paletteMove(event: PointerEvent) {
  if (palettePointer.value) {
    palettePointer.value.x = event.clientX;
    palettePointer.value.y = event.clientY;
  }
}
function paletteEnd(event: PointerEvent) {
  const drag = palettePointer.value;
  if (
    drag &&
    Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) > 5
  ) {
    const canvas = document
      .elementFromPoint(event.clientX, event.clientY)
      ?.closest(".canvas");
    if (canvas) {
      const rect = canvas.getBoundingClientRect();
      add(drag.kind, {
        x: Math.max(
          0,
          Math.min(20000, Math.round((event.clientX - rect.left) / zoom.value)),
        ),
        y: Math.max(
          0,
          Math.min(20000, Math.round((event.clientY - rect.top) / zoom.value)),
        ),
      });
    }
  }
  paletteCancel();
}
function paletteCancel() {
  palettePointer.value = null;
  window.removeEventListener("pointermove", paletteMove);
  window.removeEventListener("pointerup", paletteEnd);
  window.removeEventListener("pointercancel", paletteCancel);
}
onBeforeUnmount(paletteCancel);
function paletteDrag(event: DragEvent, value: Kind) {
  if (!props.canEdit || busy.value) {
    event.preventDefault();
    return;
  }
  event.dataTransfer?.setData("application/x-appnexus-workflow-node", value);
  if (event.dataTransfer) event.dataTransfer.effectAllowed = "copy";
}
function selectEdge(index: number) {
  selectedEdge.value = index;
  inspector.value = "connections";
}
function selectNode(id: string) {
  selectedEdge.value = -1;
  selected.value = id;
  inspector.value = "node";
}
function connect() {
  model.value.edges.push({
    from: selected.value || model.value.nodes[0]?.id || "",
    to: model.value.nodes.find((n) => n.id !== selected.value)?.id || "",
    field: null,
    value: null,
    defaultEdge: false,
  });
  inspector.value = "connections";
}
function removeEdge(index: number) {
  if (!props.canEdit || busy.value) return;
  freezePositions();
  selectedEdge.value = -1;
  model.value.edges.splice(index, 1);
}
async function confirmLeave() {
  if (busy.value) return false;
  if (!dirty.value) return true;
  try {
    await ElMessageBox.confirm(
      t("workflow.unsavedPrompt"),
      t("workflow.unsavedTitle"),
      {
        type: "warning",
        confirmButtonText: t("workflow.leave"),
        cancelButtonText: t("workflow.keepEditing"),
      },
    );
    return true;
  } catch {
    return false;
  }
}
async function close() {
  if (await confirmLeave()) emit("close");
}
onBeforeRouteLeave(confirmLeave);
function beforeUnload(event: BeforeUnloadEvent) {
  if (dirty.value) {
    event.preventDefault();
    event.returnValue = "";
  }
}
onMounted(() => window.addEventListener("beforeunload", beforeUnload));
onBeforeUnmount(() => window.removeEventListener("beforeunload", beforeUnload));
watch(
  () => JSON.stringify(model.value),
  (value) => {
    validation.value = null;
    if (value === lastSnapshot.value) return;
    undoStack.value.push(lastSnapshot.value);
    if (undoStack.value.length > 30) undoStack.value.shift();
    redoStack.value = [];
    lastSnapshot.value = value;
  },
);
</script>
<template>
  <ManagedDialog
    :model-value="true"
    :title="t('workflow.designer')"
    class="workflow-editor-dialog"
    default-maximized
    :busy="busy"
    top="24px"
    width="calc(100vw - 48px)"
    height="calc(100dvh - 48px)"
    @update:model-value="value => { if (!value) close() }"
    @opened="fitCanvas"
  >
    <template #title>
      <span class="designer-window-title"><AppIcon name="workflow" :size="20" />{{ t("workflow.designer") }}</span>
    </template>
    <template #headerActions>
      <div class="designer-window-actions">
        <el-button v-if="model.mode === 'APPROVAL' || model.approvalSummary"
          size="small" :disabled="busy" @click="summarySettingsOpen = true">
          <AppIcon name="settings" :size="15" />
          <span>{{ t("workflow.flowSettings") }}</span>
        </el-button>
        <el-radio-group
          class="designer-view-switch"
          v-model="view"
          size="small"
          :disabled="busy || configurationLoading"
          :aria-label="t('businessWorkflow.view')"
        >
          <el-radio-button value="business">{{
            t("businessWorkflow.businessView")
          }}</el-radio-button>
          <el-radio-button value="advanced">{{
            t("businessWorkflow.advancedView")
          }}</el-radio-button>
        </el-radio-group>
        <FloatingError
          v-if="error"
          :title="error" scope="error"
          type="error"
          :closable="false"
        />
        <el-popover
          v-if="hasNotices"
          v-model:visible="noticesOpen"
          placement="bottom-end"
          trigger="click"
          width="min(360px, calc(100vw - 32px))"
        >
          <template #reference>
            <el-button text :aria-label="noticeTitle" :title="noticeTitle">
              <AppIcon :name="validation?.length === 0 ? 'check' : 'information'" :size="20" />
            </el-button>
          </template>
          <div class="designer-notices" aria-live="polite">
            <strong>{{ noticeTitle }}</strong>
            <p v-if="unsupportedDocument && validation !== null">{{ t("businessWorkflow.unsupportedDocument") }}</p>
            <ul v-if="validation?.length">
              <li v-for="(issue, index) in validation" :key="index">
                <el-button link @click="locateValidationIssue(issue)">
                  {{ t("workflow.codes." + issue.split(":")[0], issue.split(":")[0]) }}
                  {{ issue.split(":")[1] || "" }}
                </el-button>
              </li>
            </ul>
            <ul v-else-if="contractIssues.length">
              <li v-for="issue in contractIssues" :key="issue">
                {{ t("workflow.codes." + issue.split(":")[0]) }}
                {{ issue.includes(":") ? t("workflow.states." + issue.split(":")[1]) : "" }}
              </li>
            </ul>
          </div>
        </el-popover>
      </div>
    </template>
    <PageHeader
      v-loading="busy"
      class="designer-header"
      :title="model.name || t('workflow.untitled')"
      always-show-title
    >
      <template #meta>
        <el-tag class="app-status-tag" :type="designerStatus.tagType">{{
          designerStatusLabel
        }}</el-tag
        ><el-tag
          v-if="publishedVersion > 0 && designerStatus.kind !== 'published'"
          class="app-status-tag"
          type="info"
        >{{
          t("workflow.liveVersion", { version: publishedVersion })
        }}</el-tag
        ><el-tag v-if="!canEdit" class="app-status-tag" type="info">{{
          t("workflow.readOnly")
        }}</el-tag>
      </template>
      <template #actions>
        <el-button size="small" :disabled="!canEdit" @click="previewOpen = true"><AppIcon name="play" :size="15" /><span>{{ t("workflow.preview") }}</span></el-button
        ><el-button size="small" v-operation="'WorkflowDefinition.versions'" v-if="revision >= 0" @click="showVersions"><AppIcon name="history" :size="15" /><span>{{ t("workflow.versions") }}</span></el-button
        ><el-button size="small" v-operation="'WorkflowDefinition.validate'" :disabled="!canEdit" @click="validate"><AppIcon name="shield" :size="15" /><span>{{ t("workflow.validate") }}</span></el-button
        ><el-button size="small" v-operation="'WorkflowDefinition.save'" :disabled="!canEdit" @click="save"><AppIcon name="save" :size="15" /><span>{{ t("workflow.saveDraft") }}</span></el-button
        ><el-popconfirm :title="t('workflow.confirmPublish')" @confirm="publish"
          ><template #reference
            ><el-button size="small" v-operation="'WorkflowDefinition.publish'"
              type="primary"
              :disabled="!canEdit || !canPublish"
              :loading="busy"
              ><AppIcon name="send" :size="15" /><span>{{ t("workflow.publish") }}</span></el-button
            ></template
          ></el-popconfirm
        >
      </template>
    </PageHeader>
    <el-alert
      v-if="outdatedBindings.length"
      type="warning"
      show-icon
      :closable="false"
      class="designer-outdated-alert"
    >
      <template #title>
        <div class="designer-outdated-row">
          <span>
            {{
              t("workflow.outdatedBindingsHint", {
                count: outdatedBindings.length,
                version: publishedVersion,
                bindings: outdatedBindings.map(item => `${item.bindingName} (v${item.boundVersion})`).join("、"),
              })
            }}
          </span>
          <el-button
            v-operation="'BusinessObject.configuration'"
            size="small"
            type="warning"
            plain
            @click="openBusinessConfigurationUpgrade"
          >
            {{ t("workflow.upgradeBusinessBinding") }}
          </el-button>
        </div>
      </template>
    </el-alert>
    <section class="designer" v-loading="busy">
    <Teleport to="body"
      ><div
        v-if="palettePointer"
        class="palette-ghost"
        :style="{
          left: palettePointer.x + 12 + 'px',
          top: palettePointer.y + 12 + 'px',
        }"
      >
        {{ t("workflow.kinds." + palettePointer.kind) }}
      </div></Teleport
    >
    <template v-if="view === 'business'">
      <el-skeleton v-if="configurationLoading" :rows="5" animated />
      <BusinessWorkflowConfiguration
        v-else-if="catalog"
        v-model="model"
        :catalog="catalog"
        :businesses="businesses"
        :validation="validation"
        :disabled="!canEdit || busy"
      />
      <el-empty v-else :description="t('businessWorkflow.catalogUnavailable')"
        ><el-button @click="loadConfiguration">{{
          t("management.refresh")
        }}</el-button></el-empty
      >
    </template>
    <div v-else class="designer-layout">
      <aside class="designer-palette" :aria-label="t('workflow.nodeLibrary')">
        <h2>{{ t("workflow.nodeLibrary") }}</h2>
        <el-input
          v-model="paletteQuery"
          size="small"
          clearable
          :placeholder="t('workflow.searchNodes')"
          :aria-label="t('workflow.searchNodes')"
        >
          <template #prefix><AppIcon name="search" :size="15" /></template>
        </el-input>
        <el-collapse v-model="expandedPaletteGroups" class="palette-groups">
          <el-collapse-item v-for="group in paletteGroups" :key="group.label"
            :name="group.label" :title="t('workflow.' + group.label)">
            <div class="palette-list">
              <el-button
                v-for="value in group.kinds"
                size="small"
                :key="value"
                :disabled="
                  !canEdit ||
                  busy ||
                  (value === 'START' && model.nodes.some((n) => n.kind === 'START'))
                "
                :draggable="canEdit && !busy"
                @dragstart="paletteDrag($event, value)"
                @pointerdown="paletteBegin($event, value)"
                @click="add(value)"
                ><AppIcon :name="workflowNodeIcons[value]" :size="17" class="node-icon" :data-kind="value" />
                <span>{{ t("workflow.kinds." + value) }}</span></el-button
              >
            </div>
          </el-collapse-item>
          <el-collapse-item name="outline" :title="t('workflow.outline')">
            <div class="node-outline">
              <el-button v-for="n in model.nodes" :key="n.id" size="small"
                :type="selected === n.id ? 'primary' : 'default'" text @click="selectNode(n.id)">
                <AppIcon :name="workflowNodeIcons[n.kind]" :size="15" class="node-icon" :data-kind="n.kind" />
                {{ n.name }}
              </el-button>
            </div>
          </el-collapse-item>
        </el-collapse>
        <el-empty v-if="!paletteGroups.length" :description="t('workflow.noMatchingNodes')" :image-size="36" />
      </aside>
      <main class="designer-stage">
        <div class="canvas-tools" role="group" :aria-label="t('workflow.designer')">
          <div class="canvas-actions">
            <el-button size="small" class="canvas-icon-button" :disabled="!canEdit || busy || !undoStack.length"
              :aria-label="t('workflow.undoStructure')" :title="t('workflow.undoStructure')"
              @click="restore(undoStack, redoStack)"><AppIcon name="undo" :size="16" /></el-button>
            <el-button size="small" class="canvas-icon-button" :disabled="!canEdit || busy || !redoStack.length"
              :aria-label="t('workflow.redoStructure')" :title="t('workflow.redoStructure')"
              @click="restore(redoStack, undoStack)"><AppIcon name="redo" :size="16" /></el-button>
            <el-radio-group v-model="canvasMode" class="canvas-mode" size="small" :aria-label="t('workflow.canvasMode')">
              <el-radio-button value="select" :title="t('workflow.selectTool')" :aria-label="t('workflow.selectTool')">
                <AppIcon name="cursor" :size="16" /><span class="canvas-tool-label">{{ t("workflow.selectTool") }}</span>
              </el-radio-button>
              <el-radio-button value="pan" :title="t('workflow.panTool')" :aria-label="t('workflow.panTool')">
                <AppIcon name="hand" :size="16" /><span class="canvas-tool-label">{{ t("workflow.panTool") }}</span>
              </el-radio-button>
            </el-radio-group>
            <el-button size="small" class="canvas-icon-button" :aria-label="t('workflow.fitCanvas')"
              :title="t('workflow.fitCanvas')" @click="fitCanvas"><AppIcon name="target" :size="16" /></el-button>
            <el-dropdown :disabled="!canEdit || busy || model.nodes.length >= 100" trigger="click" @command="(kind: Kind) => add(kind)">
              <el-button size="small" :disabled="!canEdit || busy || model.nodes.length >= 100">
                <AppIcon name="add" :size="16" /><span>{{ t("workflow.addNode") }}</span>
                <AppIcon name="arrowDown" :size="16" />
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <template v-for="(group, index) in nodeGroups" :key="group.label">
                    <el-dropdown-item v-for="(kind, itemIndex) in group.kinds" :key="kind"
                      :command="kind" :divided="index > 0 && itemIndex === 0"
                      :disabled="kind === 'START' && model.nodes.some(node => node.kind === 'START')">
                      <AppIcon :name="workflowNodeIcons[kind]" :size="16" />
                      {{ t("workflow.kinds." + kind) }}
                    </el-dropdown-item>
                  </template>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button size="small"
              v-if="selectedEdge >= 0"
              type="danger"
              :disabled="!canEdit || busy"
              @click="removeEdge(selectedEdge)"
              ><AppIcon name="delete" :size="16" /><span>{{ t("workflow.deleteConnection") }}</span></el-button
            >
            <el-button size="small" :disabled="!canEdit || !node" @click="connect"><AppIcon name="link" :size="16" /><span>{{ t("workflow.addConnection") }}</span></el-button
            ><el-popconfirm
              :title="t('workflow.confirmRemoveNode')"
              width="min(280px, calc(100vw - 32px))"
              :confirm-button-text="t('workflow.removeNode')"
              :cancel-button-text="t('organization.cancel')"
              confirm-button-type="danger"
              cancel-button-type="default"
              icon-color="var(--el-color-danger)"
              @confirm="remove"
              ><template #reference
                ><el-button size="small" :disabled="!canEdit || !node" type="danger" plain><AppIcon name="delete" :size="16" /><span>{{ t("workflow.removeNode") }}</span></el-button></template
              ></el-popconfirm
            >
          </div>
          <div class="canvas-display-tools">
          <el-checkbox v-model="showGrid" size="small">{{ t("workflow.showGrid") }}</el-checkbox>
          <el-tooltip :content="t('workflow.dragHint')">
            <span tabindex="0" class="canvas-help" :aria-label="t('workflow.dragHint')">
              <AppIcon name="information" :size="16" />
            </span>
          </el-tooltip>
          </div>
        </div>
        <div class="canvas-viewport">
          <div ref="canvasViewport" class="canvas-scroll"
            :class="{ 'show-grid': showGrid, 'pan-mode': canvasMode === 'pan', 'is-panning': panning }"
            :style="{ backgroundPosition: `${panOffset.x}px ${panOffset.y}px` }"
            @pointerdown="startPan" @pointermove="movePan"
            @pointerup="stopPan" @pointercancel="stopPan" @lostpointercapture="stopPan">
            <WorkflowCanvas
              :model="model"
              :selected="selected"
              :zoom="zoom"
              :editable="canEdit && !busy && canvasMode === 'select'"
              :inert="canvasMode === 'pan'"
              :style="{ transform: `translate(${panOffset.x}px, ${panOffset.y}px)` }"
              :selected-edge="selectedEdge"
              @move="moveNode"
              @connect="wireNodes"
              @drop-node="add"
              @select-edge="selectEdge"
              @delete-edge="removeEdge"
              @select="selectNode"
            />
          </div>
          <div v-if="model.nodes.length" class="canvas-overview">
            <span>{{ t("workflow.graphOverview") }}</span>
            <svg :viewBox="`0 0 ${overview.width} ${overview.height}`" aria-hidden="true">
              <template v-for="(edge, index) in model.edges" :key="index">
                <line v-if="overview.positions[edge.from] && overview.positions[edge.to]"
                  :x1="overview.positions[edge.from].x + WORKFLOW_NODE_WIDTH / 2" :y1="overview.positions[edge.from].y + WORKFLOW_NODE_HEIGHT / 2"
                  :x2="overview.positions[edge.to].x + WORKFLOW_NODE_WIDTH / 2" :y2="overview.positions[edge.to].y + WORKFLOW_NODE_HEIGHT / 2"
                  vector-effect="non-scaling-stroke" />
              </template>
              <rect v-for="point in model.nodes" :key="point.id"
                :x="overview.positions[point.id].x" :y="overview.positions[point.id].y"
                :width="WORKFLOW_NODE_WIDTH" :height="WORKFLOW_NODE_HEIGHT" rx="8" :class="{ 'is-selected': point.id === selected }"
                vector-effect="non-scaling-stroke" />
            </svg>
          </div>
        </div>
        <footer class="canvas-footer">
          <span>
            {{ model.nodes.length }} {{ t("workflow.nodeCount") }} ·
            {{ model.edges.length }} {{ t("workflow.edgeCount") }}
            <template v-if="selectedName"> · {{ selectedName }}</template>
          </span>
          <div class="canvas-actions canvas-zoom">
            <el-button text size="small" :disabled="zoom <= 0.5"
              :aria-label="t('workflow.zoomOut')" @click="zoom = Math.max(0.5, zoom - 0.1)">−</el-button>
            <el-button text size="small" :aria-label="t('workflow.resetZoom')" @click="zoom = 1"
              >{{ Math.round(zoom * 100) }}%</el-button>
            <el-button text size="small" :disabled="zoom >= 1.5"
              @click="zoom = Math.min(1.5, zoom + 0.1)"
              :aria-label="t('workflow.zoomIn')"
              >+</el-button>
          </div>
        </footer>
      </main>
      <aside class="designer-inspector" :aria-label="t('workflow.properties')">
        <el-config-provider size="small">
        <el-tabs v-model="inspector" stretch
          ><el-tab-pane name="node" :label="t('workflow.nodeProperties')"
            ><div class="inspector-body">
              <div v-if="node" class="node-inspector-heading">
                <AppIcon :name="workflowNodeIcons[node.kind]" :size="20" class="node-icon" :data-kind="node.kind" />
                <h3>{{ selectedName }}</h3>
                <el-tag size="small">{{ t("workflow.kinds." + node.kind) }}</el-tag>
              </div>
              <h3 v-if="node" class="inspector-section-title"><AppIcon name="settings" :size="14" />{{ t("workflow.basicConfiguration") }}</h3>
              <el-form
                v-if="node"
                label-position="left"
                label-width="42%"
                :disabled="!canEdit || busy"
                class="node-form"
                ><el-form-item :label="t('workflow.nodeId')" class="full"
                  ><el-input :model-value="node.id" readonly /></el-form-item
                ><el-form-item :label="t('workflow.name')" required
                  ><el-input
                    v-model="node.name"
                    maxlength="100" /></el-form-item
                ><el-form-item :label="t('workflow.nodeType')"
                  ><el-select v-model="node.kind"
                    ><el-option
                      v-for="value in kinds"
                      :key="value"
                      :value="value"
                      :label="t('workflow.kinds.' + value)" /></el-select
                ></el-form-item>
                <template v-if="['REVIEW', 'HANDLE'].includes(node.kind)"
                  ><el-form-item :label="t('workflow.completion')"
                    ><el-select v-model="node.completion"
                      ><el-option
                        v-for="value in ['ALL', 'ANY', 'SEQUENTIAL']"
                        :key="value"
                        :value="value"
                        :label="
                          t('workflow.completions.' + value)
                        " /></el-select></el-form-item
                  ><el-form-item
                    ><el-checkbox v-model="node.allowSelf">{{ t("workflow.allowSelf") }}</el-checkbox></el-form-item
                  ><el-form-item
                    v-if="node.kind === 'HANDLE'"
                    ><el-checkbox v-model="node.separate">{{ t("workflow.separate") }}</el-checkbox></el-form-item
                  >
                  <div class="full">
                    <h3>{{ t("workflow.people") }}</h3>
                    <div
                      v-for="(person, i) in node.people"
                      :key="i"
                      class="toolbar inspector-person-row"
                    >
                      <el-select v-model="person.kind"
                        ><el-option
                          v-for="value in ['MEMBER', 'LEADER', 'POSITION']"
                          :key="value"
                          :value="value"
                          :label="
                            t('workflow.peopleKinds.' + value)
                          " /></el-select
                      ><el-input
                        v-if="person.kind !== 'LEADER'"
                        v-model="person.reference"
                        :aria-label="t('workflow.reference')"
                        :placeholder="t('workflow.reference')"
                      /><el-button @click="node.people.splice(i, 1)">{{
                        t("workflow.remove")
                      }}</el-button>
                    </div>
                    <el-button
                      @click="
                        node.people.push({ kind: 'LEADER', reference: '' })
                      "
                      >{{ t("workflow.addPerson") }}</el-button
                    >
                  </div></template
                >
                <el-form-item
                  v-if="
                    ['REVIEW', 'HANDLE', 'ACTION', 'WAIT'].includes(node.kind)
                  "
                  :label="t('workflow.capability')" class="full"
                  ><el-select
                    v-model="node.capability"
                    clearable
                    filterable
                    @change="changeCapability"
                    ><el-option
                      v-for="b in businesses"
                      :key="b.key"
                      :value="b.key"
                      :label="b.name" /></el-select
                ></el-form-item>
                <el-form-item :label="t('workflow.timeoutSeconds')"
                  ><el-input-number
                    v-model="node.timeoutSeconds"
                    :min="60"
                    :max="2592000" /></el-form-item
                ><el-form-item
                  v-if="['ACTION', 'WAIT'].includes(node.kind)"
                  :label="t('workflow.retries')"
                  ><el-input-number
                    v-model="node.retries"
                    :min="0"
                    :max="5" /></el-form-item
                ><el-form-item
                  v-if="node.kind === 'FORK'"
                  :label="t('workflow.join')" class="full"
                  ><el-select v-model="node.join"
                    ><el-option
                      v-for="n in model.nodes.filter((n) => n.kind === 'JOIN')"
                      :key="n.id"
                      :value="n.id"
                      :label="n.name" /></el-select
                ></el-form-item>
                <el-form-item
                  v-if="['REVIEW', 'HANDLE'].includes(node.kind) && capability"
                  :label="t('workflow.requiredFields')" class="full"
                  ><el-select v-model="node.required" multiple
                    ><el-option
                      v-for="field in capability.inputs"
                      :key="field"
                      :value="field"
                      :label="field" /></el-select
                ></el-form-item>
                <div
                  v-if="capability && ['ACTION', 'WAIT'].includes(node.kind)"
                  class="full"
                >
                  <h3>{{ t("workflow.inputMapping") }}</h3>
                  <el-form-item
                    v-for="field in capability.inputs"
                    :key="field"
                    :label="field"
                    ><el-select
                      v-model="node.input[field]"
                      filterable
                      allow-create
                      clearable
                      :placeholder="t('workflow.mappingHint')"
                      ><el-option
                        v-for="f in fields"
                        :key="f"
                        :value="f"
                        :label="f" /></el-select
                  ></el-form-item></div
              ></el-form>
              <el-empty
                v-if="!node"
                :description="t('workflow.selectNode')"
              /></div></el-tab-pane
          ><el-tab-pane name="flow" :label="t('workflow.flowSettings')"
            ><div class="inspector-body">
              <el-collapse v-model="expandedFlowSections" class="inspector-sections">
              <el-collapse-item name="basic">
                <template #title><span class="inspector-section-label"><AppIcon name="settings" :size="14" />{{ t("workflow.basicConfiguration") }}</span></template>
                  <el-form
                    label-position="left"
                    label-width="42%"
                    :disabled="!canEdit || busy"
                    class="definition-form"
                    ><el-form-item :label="t('workflow.name')" required
                      ><el-input
                        v-model="model.name"
                        maxlength="100" /></el-form-item
                    ><el-form-item :label="t('workflow.objectType')" required
                      ><el-input
                        v-model="model.objectType"
                        maxlength="64" /></el-form-item
                    ><el-form-item :label="t('workflow.purpose')" required
                      ><el-input
                        v-model="model.purpose"
                        maxlength="64" /></el-form-item
                    ><el-form-item :label="t('workflow.mode')"
                      ><template #label>{{t('workflow.mode')}}<InfoHint :content="
                      t(
                        model.mode === 'APPROVAL'
                          ? 'workflow.approvalBoundary'
                          : 'workflow.businessBoundary',
                      )
                    " /></template><el-select v-model="model.mode"
                        ><el-option
                          v-for="mode in ['APPROVAL', 'BUSINESS']"
                          :key="mode"
                          :value="mode"
                          :label="
                            t('workflow.modes.' + mode)
                          " /></el-select></el-form-item
                    ><el-form-item :label="t('workflow.entryCapability')" class="full" required
                      ><template #label>{{t('workflow.entryCapability')}}<InfoHint v-if="!businesses.length" :content="t('workflow.noCapabilities')" /></template><el-select v-model="model.entryCapability" filterable
                        ><el-option
                          v-for="b in businesses"
                          :key="b.key"
                          :value="b.key"
                          :label="b.name" /></el-select></el-form-item
                  ></el-form>

              </el-collapse-item>
              <el-collapse-item name="routing">
                <template #title><span class="inspector-section-label"><AppIcon name="branch" :size="14" />{{ t("workflow.routingConfiguration") }}</span></template>
                  <div class="inspector-rule-heading">
                    <h4>{{ t("workflow.matches") }}</h4>
                    <el-button
                      :disabled="!canEdit"
                      @click="model.matches.push({ field: '', value: '' })"
                      >{{ t("workflow.addMatch") }}</el-button
                    >
                  </div>
                  <div v-for="(match, i) in model.matches" :key="i" class="toolbar">
                    <el-select v-model="match.field" :disabled="!canEdit"
                      ><el-option
                        v-for="f in fields"
                        :key="f"
                        :value="f"
                        :label="f" /></el-select
                    ><el-input
                      v-model="match.value"
                      :disabled="!canEdit"
                      :aria-label="t('workflow.equals')"
                    /><el-button
                      :disabled="!canEdit"
                      @click="model.matches.splice(i, 1)"
                      >{{ t("workflow.remove") }}</el-button
                    >
                  </div>
                  <el-form v-if="model.mode === 'APPROVAL'" label-position="left" label-width="42%"
                    ><h3>{{ t("workflow.terminalActions") }}</h3>
                    <el-form-item
                      v-for="result in ['APPROVED', 'REJECTED', 'WITHDRAWN']"
                      :key="result"
                      :label="t('workflow.states.' + result)"
                      ><el-select
                        :model-value="model.terminalActions[result]"
                        clearable
                        :disabled="!canEdit"
                        @update:model-value="
                          (value) => {
                            if (value) model.terminalActions[result] = value;
                            else delete model.terminalActions[result];
                          }
                        "
                        ><el-option
                          v-for="b in businesses"
                          :key="b.key"
                          :value="b.key"
                          :label="b.name" /></el-select></el-form-item
                  ></el-form>
                  <el-form label-position="left" label-width="42%"
                    ><el-form-item :label="t('workflow.withdrawalCapability')"
                      ><el-select
                        v-model="model.withdrawalCapability"
                        clearable
                        :disabled="!canEdit"
                        ><el-option
                          v-for="b in businesses"
                          :key="b.key"
                          :value="b.key"
                          :label="b.name" /></el-select
                    ></el-form-item>
                    </el-form>
              </el-collapse-item>
              <el-collapse-item name="copies">
                <template #title><span class="inspector-section-label"><AppIcon name="user" :size="14" />{{ t("workflow.copies") }}</span></template>
                    <div
                      v-for="(person, i) in model.copies || []"
                      :key="i"
                      class="toolbar inspector-person-row"
                    >
                      <el-select v-model="person.kind" :disabled="!canEdit"
                        ><el-option
                          v-for="value in ['MEMBER', 'LEADER', 'POSITION']"
                          :key="value"
                          :value="value"
                          :label="t('workflow.peopleKinds.' + value)" /></el-select
                      ><el-input
                        v-if="person.kind !== 'LEADER'"
                        v-model="person.reference"
                        :disabled="!canEdit"
                        :aria-label="t('workflow.reference')"
                      /><el-button
                        :disabled="!canEdit"
                        @click="model.copies?.splice(i, 1)"
                        >{{ t("workflow.remove") }}</el-button
                      >
                    </div>
                    <el-button
                      :disabled="!canEdit"
                      @click="
                        (model.copies ??= []).push({
                          kind: 'LEADER',
                          reference: '',
                        })
                      "
                      >{{ t("workflow.addPerson") }}</el-button
                    >
              </el-collapse-item>
              </el-collapse>
            </div></el-tab-pane
          ><el-tab-pane name="connections" :label="t('workflow.connections')"
            ><div class="inspector-body">
              <div class="connections-heading">
                <h3>{{ t("workflow.connections") }}</h3>
                <el-button :disabled="!canEdit" @click="connect">{{
                  t("workflow.addConnection")
                }}</el-button>
              </div>
              <el-empty
                v-if="!model.edges.length"
                :description="t('workflow.noConnections')"
              />
              <el-form
                v-for="(edge, i) in model.edges"
                :key="i"
                class="edge-card"
                :class="{ 'selected-edge': selectedEdge === i }"
                label-position="top"
                :disabled="!canEdit || busy"
                ><div class="connections-heading">
                  <strong>{{ i + 1 }}</strong
                  ><el-button type="danger" link @click="removeEdge(i)">{{
                    t("workflow.remove")
                  }}</el-button>
                </div>
                <el-form-item :label="t('workflow.from')"
                  ><el-select v-model="edge.from"
                    ><el-option
                      v-for="n in model.nodes"
                      :key="n.id"
                      :value="n.id"
                      :label="n.name" /></el-select></el-form-item
                ><el-form-item :label="t('workflow.to')"
                  ><el-select v-model="edge.to"
                    ><el-option
                      v-for="n in model.nodes"
                      :key="n.id"
                      :value="n.id"
                      :label="n.name" /></el-select></el-form-item
                ><template
                  v-if="
                    model.nodes.find((n) => n.id === edge.from)?.kind ===
                    'CHOICE'
                  "
                  ><el-form-item
                    ><el-checkbox v-model="edge.defaultEdge">{{ t("workflow.defaultEdge") }}</el-checkbox></el-form-item
                  ><template v-if="!edge.defaultEdge"
                    ><el-form-item :label="t('workflow.condition')"
                      ><el-select v-model="edge.field" clearable
                        ><el-option
                          v-for="f in fields"
                          :key="f"
                          :value="f"
                          :label="f" /></el-select></el-form-item
                    ><el-form-item :label="t('businessWorkflow.operator')"
                      ><el-select
                        :model-value="edge.operator || 'EQ'"
                        @update:model-value="edge.operator = $event"
                        ><el-option
                          v-for="op in ['EQ', 'NE', 'NUM_EQ', 'NUM_NE', 'GT', 'GE', 'LT', 'LE']"
                          :key="op"
                          :value="op"
                          :label="
                            t('businessWorkflow.operators.' + op)
                          " /></el-select
                    ></el-form-item>
                    <el-form-item :label="t('workflow.equals')"
                      ><el-input
                        v-model="
                          edge.value
                        " /></el-form-item></template></template
              ></el-form></div></el-tab-pane
        ></el-tabs>
        </el-config-provider>
      </aside>
    </div>
    <ManagedDialog
      v-model="summarySettingsOpen"
      :title="t('workflow.approvalSummarySettings')"
      width="min(680px, calc(100vw - 32px))"
      :busy="busy"
    >
      <FloatingError
        v-if="error"
        :title="error"
        scope="error"
        type="error"
        :closable="false"
      />
      <el-form label-position="top" :disabled="!canEdit || busy">
        <el-form-item :label="t('workflow.approvalSummaryTitle')">
          <el-input :model-value="model.approvalSummary?.title"
            :disabled="model.mode !== 'APPROVAL'" maxlength="100"
            @focus="summaryFocusField = 'title'"
            @update:model-value="updateApprovalSummary('title', $event)" />
        </el-form-item>
        <el-form-item>
          <el-checkbox :model-value="model.approvalSummary?.markdown ?? false"
            :disabled="model.mode !== 'APPROVAL'"
            @update:model-value="model.approvalSummary = { ...model.approvalSummary, markdown: $event === true }">
            {{ t("workflow.approvalSummaryMarkdown") }}
          </el-checkbox>
        </el-form-item>
        <el-form-item :label="t('workflow.approvalSummaryDescription')">
          <el-input :model-value="model.approvalSummary?.description"
            :disabled="model.mode !== 'APPROVAL'" type="textarea"
            :autosize="{ minRows: 6, maxRows: 12 }" maxlength="500" show-word-limit
            @focus="summaryFocusField = 'description'"
            @update:model-value="updateApprovalSummary('description', $event)" />
          <div class="approval-summary-variables">
            <span class="approval-summary-variables__label">{{ t("workflow.approvalSummaryInsertVariable") }}</span>
            <el-tag
              v-for="field in summaryAllowedVariables"
              :key="field"
              size="small"
              effect="plain"
              class="approval-summary-variable-chip"
              @click="insertSummaryVariable(field)"
            >
              {{ `\{\{${field}\}\}` }}
            </el-tag>
          </div>
          <el-alert
            v-if="unknownSummaryVariables.length"
            type="warning"
            show-icon
            :closable="false"
            class="approval-summary-warning"
            :title="t('workflow.approvalSummaryUnknownVariables', { fields: unknownSummaryVariables.map(item => `{{${item}}}`).join(', ') })"
          />
          <div class="approval-summary-hints">
            <small>{{ t("workflow.approvalSummaryHint", summaryVariables) }}</small>
            <small v-if="model.approvalSummary?.markdown">
              {{ t("workflow.approvalSummaryMarkdownHint") }}
            </small>
            <small>{{ t("workflow.approvalSummaryPublishHint") }}</small>
          </div>
        </el-form-item>
      </el-form>
      <div
        v-if="summaryPreview.title || summaryPreview.description"
        class="approval-summary-preview"
      >
        <div class="approval-summary-preview__header">
          <span>{{ t("workflow.approvalSummaryLivePreview") }}</span>
          <span v-if="summaryPreview.title" class="approval-summary-preview__title">{{ summaryPreview.title }}</span>
        </div>
        <ApprovalSummaryDescription
          v-if="summaryPreview.description"
          :description="summaryPreview.description"
          :markdown="model.approvalSummary?.markdown"
        />
      </div>
      <el-button v-if="model.approvalSummary && model.mode !== 'APPROVAL'"
        :disabled="!canEdit || busy" @click="model.approvalSummary = null">
        {{ t("workflow.clearApprovalSummary") }}
      </el-button>
      <template #footer>
        <div class="approval-summary-actions">
          <el-button :disabled="busy" @click="summarySettingsOpen = false">
            {{ t("organization.cancel") }}
          </el-button>
          <el-button
            v-operation="'WorkflowDefinition.save'"
            :type="canPublish ? 'default' : 'primary'"
            :disabled="!canEdit"
            :loading="busy"
            @click="saveSummary"
          >
            {{ t("workflow.saveDraft") }}
          </el-button>
          <el-popconfirm
            v-if="canPublish"
            :title="t('workflow.confirmPublish')"
            @confirm="publishSummary"
          >
            <template #reference>
              <el-button
                v-operation="'WorkflowDefinition.publish'"
                type="primary"
                :disabled="!canEdit || !canPublish"
                :loading="busy"
              >
                <AppIcon name="send" :size="15" />
                <span>{{ t("workflow.saveAndPublish") }}</span>
              </el-button>
            </template>
          </el-popconfirm>
        </div>
      </template>
    </ManagedDialog>
    <ManagedDialog
      v-model="previewOpen"
      :title="t('workflow.preview')"
      width="min(700px, calc(100vw - 32px))"
      ><template #title><span class="info-hint-title">{{t('workflow.preview')}}<InfoHint :content="t('workflow.previewHint')" /></span></template><FloatingError
        v-if="error"
        :title="error" scope="error"
        type="error"
        :closable="false" /><el-form label-position="top"
        ><el-form-item
          v-for="field in view === 'business' && currentProfile
            ? currentProfile.fields.map((f) => f.key)
            : fields"
          :key="field"
          :label="
            (locale.startsWith('en')
              ? currentProfile?.fields.find((f) => f.key === field)?.nameEn
              : currentProfile?.fields.find((f) => f.key === field)?.nameZh) ||
            field
          "
          ><el-input v-model="sample[field]" /></el-form-item
        ><el-button v-operation="'WorkflowDefinition.preview'" :loading="busy" @click="preview">{{
          t("workflow.preview")
        }}</el-button></el-form
      ><el-steps direction="vertical"
        ><el-step
          v-for="(id, i) in trace"
          :key="i"
          :title="model.nodes.find((n) => n.id === id)?.name || id"
          status="success" /></el-steps
    ></ManagedDialog>
    <ManagedDialog
      v-model="history"
      :title="t('workflow.versions')"
      width="min(1000px, calc(100vw - 32px))"
      ><el-tabs
        ><el-tab-pane
          v-for="version in versions"
          :key="version.version"
          :label="String(version.version)"
          ><WorkflowCanvas
            :model="JSON.parse(version.model)"
            selected=""
            @select="() => {}"
          />
          <pre class="version-json">{{
            JSON.stringify(JSON.parse(version.model), null, 2)
          }}</pre>
        </el-tab-pane></el-tabs
      ></ManagedDialog
    >
    </section>
  </ManagedDialog>
</template>
<style scoped>
/* 全屏编辑器脱离应用壳滚动区，移动端由编辑区滚动，工具栏保留在视口顶部。 */
:global(.workflow-editor-dialog > .el-dialog__body) {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  padding: 0;
  container-type: inline-size;
  overflow: hidden;
}

.palette-ghost {
  position: fixed;
  z-index: 3000;
  pointer-events: none;
  padding: 12px 20px;
  border: 1px solid var(--el-color-primary);
  border-radius: var(--el-border-radius-base);
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
}
.palette-list .el-button {
  touch-action: none;
}
.designer {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: auto;
  gap: var(--app-section-gap, 8px);
  background: var(--el-bg-color);
}
.designer-header {
  flex: none;
  padding: 4px var(--app-content-padding, 8px);
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.designer-window-title,
.node-inspector-heading {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.designer-window-title > svg {
  color: var(--el-color-primary);
}
.designer-header .el-button svg {
  margin-inline-end: 4px;
}
.canvas-actions .el-button svg {
  margin-inline-end: 5px;
}
.node-inspector-heading {
  flex-wrap: wrap;
  width: 100%;
  margin-bottom: var(--app-section-gap, 8px);
}
.node-inspector-heading h3 {
  margin: 0;
}
.designer-header :deep(.page-header__title-row) {
  flex-wrap: wrap;
}
.designer-header :deep(h1) {
  font-size: var(--el-font-size-medium);
}
.designer-header :deep(.page-header__actions) {
  gap: 4px;
}
.designer-header :deep(.el-button--small) {
  min-height: 28px;
  padding-inline: 8px;
}
.toolbar,
.canvas-tools,
.canvas-footer,
.connections-heading {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.designer-window-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
.designer-view-switch :deep(.el-radio-button__inner) {
  color: var(--el-text-color-regular);
  background: transparent;
  border: 0;
  border-bottom: 2px solid transparent;
  border-radius: 0;
  box-shadow: none;
}
.designer-view-switch :deep(.is-active .el-radio-button__inner) {
  color: var(--el-color-primary);
  border-bottom-color: var(--el-color-primary);
}
.designer-notices {
  max-height: min(360px, 45dvh);
  overflow: auto;
  overflow-wrap: anywhere;
}
.designer-notices ul {
  margin: 8px 0 0;
  padding-inline-start: 18px;
}
.designer-notices :deep(.el-button) {
  max-width: 100%;
  height: auto;
  white-space: normal;
  text-align: start;
}
.designer-layout {
  display: grid;
  grid-template-columns: clamp(168px, 13.5%, 224px) minmax(280px, 1fr) clamp(260px, 22%, 360px);
  flex: 1 0 320px;
  grid-template-rows: minmax(0, 1fr);
  border-top: 1px solid var(--el-border-color-lighter);
}
.designer-palette {
  padding:var(--app-content-padding,12px);
  border-right: 1px solid var(--el-border-color-lighter);
  overflow: auto;
  background: var(--el-bg-color);
}
.designer-palette h2 {
  font-size: 14px;
  font-weight: 600;
  margin: 0 0 8px;
}
.palette-groups {
  margin-top: var(--app-section-gap, 8px);
  --el-collapse-border-color: transparent;
  --el-collapse-header-height: 32px;
  --el-collapse-header-text-color: var(--el-text-color-primary);
}
.palette-groups :deep(.el-collapse-item__header) {
  font-weight: 600;
}
.palette-groups :deep(.el-collapse-item__content) {
  padding-bottom: var(--app-section-gap, 8px);
}
.node-icon {
  color: var(--el-color-primary);
}
.node-icon[data-kind="START"] {
  color: var(--el-color-success);
}
.node-icon[data-kind="END"] {
  color: var(--el-color-danger);
}
.node-icon[data-kind="ACTION"] {
  color: var(--el-color-warning);
}
.palette-groups .node-icon {
  margin-inline-end: 6px;
}
.palette-list,
.node-outline {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.palette-list .el-button,
.node-outline .el-button {
  margin: 0;
  justify-content: flex-start;
  min-height: 30px;
  white-space: normal;
}
.palette-list .el-button {
  background: var(--el-fill-color-blank);
  border-color: var(--el-border-color-light);
}
.palette-list .el-button:hover:not(.is-disabled) {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-5);
}
.designer-stage {
  display: flex;
  flex-direction: column;
  min-width: 0;
  background: var(--el-fill-color-lighter);
}
.canvas-tools,
.canvas-footer {
  padding: 4px var(--app-content-padding, 8px);
  justify-content: space-between;
  background: var(--el-bg-color);
}
.canvas-tools {
  --workflow-toolbar-control-size: 32px;
  min-height: 40px;
  flex: none;
  flex-wrap: nowrap;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.canvas-help {
  display: inline-flex;
  flex: none;
}
.canvas-tools .canvas-actions {
  min-width: 0;
  flex-wrap: nowrap;
  overflow-x: auto;
  padding-block: 2px;
}
/* 图标按钮与带文案的按钮共用高度；文字按钮宽度随当前语言内容扩展。 */
.canvas-tools .canvas-actions .el-button,
.canvas-mode :deep(.el-radio-button__inner) {
  box-sizing: border-box;
  height: var(--workflow-toolbar-control-size);
}
.canvas-tools .canvas-actions .el-button {
  flex: none;
}
.canvas-tools .canvas-actions .canvas-icon-button {
  width: var(--workflow-toolbar-control-size);
  padding: 0;
}
.canvas-actions {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.canvas-actions .el-button + .el-button {
  margin-left: 0;
}
.canvas-tools > span,
.canvas-footer > span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.canvas-viewport {
  position: relative;
  display: flex;
  flex: 1;
  min-height: 0;
  min-width: 0;
}
.canvas-overview {
  position: absolute;
  inset-inline-start: 8px;
  bottom: 8px;
  width: 140px;
  padding: 6px 8px;
  pointer-events: none;
  font-size: var(--el-font-size-extra-small);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.canvas-overview svg {
  display: block;
  width: 100%;
  height: 48px;
}
.canvas-overview :is(line, rect) {
  stroke: var(--el-border-color-darker);
}
.canvas-overview rect {
  fill: var(--el-bg-color);
}
.canvas-overview rect.is-selected {
  fill: var(--el-color-primary);
  stroke: var(--el-color-primary);
}
.canvas-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  /* 画布坐标与连线命中依赖此安全区域，不按外围面板密度压缩。 */
  padding: 24px;
}
.canvas-scroll.show-grid {
  background-image: radial-gradient(var(--el-border-color) 1px, transparent 1px);
  background-size: 16px 16px;
}
.canvas-scroll.pan-mode {
  cursor: grab;
  touch-action: none;
}
.canvas-scroll.is-panning {
  cursor: grabbing;
}
.canvas-actions .canvas-icon-button svg {
  margin-inline-end: 0;
}
.canvas-mode,
.canvas-display-tools {
  display: flex;
  flex: none;
  align-items: center;
  gap: 6px;
}
.canvas-mode {
  gap: 0;
}
.canvas-tool-label {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}
.canvas-mode :deep(.el-radio-button__inner) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: var(--workflow-toolbar-control-size);
  padding: 0;
}
.canvas-tools .canvas-actions > .el-dropdown {
  flex: none;
}
.canvas-display-tools {
  margin-inline-start: auto;
}
.canvas-footer {
  border-top: 1px solid var(--el-border-color-lighter);
}
.designer-inspector {
  border-left: 1px solid var(--el-border-color-lighter);
  min-width: 0;
  min-height: 0;
  overflow: auto;
  background: var(--el-bg-color);
}
.designer-inspector :deep(.el-tabs__header) {
  margin: 0;
  padding: 0 var(--app-content-padding, 8px);
  position: sticky;
  top: 0;
  z-index: 2;
  background: var(--el-bg-color);
}
/* 配置栏与画布共用桌面网格高度；只有栏内内容滚动，页签始终可见。 */
.designer-inspector :deep(.el-tabs__item) {
  height: 36px;
  padding-inline: 6px;
}
.inspector-body {
  padding: var(--app-content-padding, 8px);
}
.inspector-body :deep(.el-form-item) {
  min-width: 0;
  margin-bottom: 8px;
}
.inspector-body :deep(.el-form-item__label) {
  height: auto;
  line-height: 1.35;
  margin-bottom: 3px;
  overflow-wrap: anywhere;
}
.inspector-body :deep(.el-input-number) {
  width: 100%;
}
.inspector-body h3 {
  font-size: 13px;
  font-weight: 600;
  margin: 10px 0 6px;
  overflow-wrap: anywhere;
}
.inspector-body > h3:first-child,
.connections-heading > h3 {
  margin-top: 0;
}
.inspector-body .inspector-section-title {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: var(--app-section-gap, 8px) 0;
  padding: 6px 8px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-color-primary-light-9);
}
.inspector-sections {
  --el-collapse-border-color: transparent;
  --el-collapse-header-height: 32px;
}
.inspector-sections :deep(.el-collapse-item__header) {
  padding-inline: 8px;
  border-radius: var(--el-border-radius-base);
  background: var(--el-color-primary-light-9);
}
.inspector-sections :deep(.el-collapse-item__content) {
  padding: var(--app-section-gap, 8px) 0;
}
.inspector-section-label,
.inspector-rule-heading {
  display: flex;
  align-items: center;
  gap: 6px;
}
.inspector-section-label {
  font-weight: 600;
}
.inspector-rule-heading {
  justify-content: space-between;
  flex-wrap: wrap;
}
.inspector-rule-heading h4 {
  margin: 0;
}
.inspector-sections :deep(.el-form-item__label) {
  align-self: center;
  margin-bottom: 0;
}
.inspector-sections :deep(.el-select) {
  width: 100%;
}
.inspector-body h4 {
  margin: 0 0 6px;
  font-size: var(--el-font-size-small);
  font-weight: 500;
}
.definition-form :deep(.el-form-item__label),
.node-form :deep(.el-form-item__label) {
  align-self: center;
  margin-bottom: 0;
}
.definition-form :deep(.el-select),
.node-form :deep(.el-select) {
  width: 100%;
}
.full {
  grid-column: 1/-1;
}
.toolbar > .el-select,
.toolbar > .el-input {
  width: 100%;
  min-width: 0;
}
.toolbar > .el-select {
  flex: 1;
}
.inspector-person-row {
  flex-wrap: nowrap;
  gap: 4px;
}
.inspector-person-row > .el-select,
.inspector-person-row > .el-input {
  flex: 1 1 0;
  width: auto;
  min-width: 0;
}
.inspector-person-row > .el-button {
  flex: none;
  padding-inline: 6px;
}
.toolbar + .toolbar {
  margin-top: 8px;
}
.connections-heading {
  justify-content: space-between;
}
.edge-card.selected-edge {
  border-color: var(--el-color-primary);
}
.edge-card {
  padding: var(--app-content-padding, 8px);
  margin-top: var(--app-section-gap, 8px);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.edge-card :deep(.el-form-item:last-child) {
  margin-bottom: 0;
}
.version-json {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  max-height: 360px;
  overflow: auto;
}
@container (max-width: 1200px) {
  .designer-layout {
    grid-template-columns: 144px minmax(220px, 1fr) 248px;
  }
}
@container (max-width: 900px) {
  .designer-layout {
    flex: none;
    grid-template-columns: 150px minmax(0, 1fr);
    grid-template-rows: auto;
  }
  .designer-inspector {
    grid-column: 1/-1;
    border-left: 0;
    border-top: 1px solid var(--el-border-color-lighter);
    max-height: none;
    overflow: visible;
  }
  .designer-stage {
    min-height: 420px;
  }
  .designer-palette {
    max-height: 480px;
  }
}
@container (max-width: 600px) {
  .designer-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .designer-palette {
    border-right: 0;
    border-bottom: 1px solid var(--el-border-color-lighter);
    max-height: none;
  }
  .palette-list {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .node-outline {
    flex-direction: row;
    flex-wrap: wrap;
  }
  .designer-stage {
    min-height: 380px;
  }
  .designer-inspector {
    grid-column: auto;
  }
  .designer-inspector :deep(.el-tabs__item) {
    height: 44px;
  }
  .inspector-body :deep(.el-button),
  .inspector-body :deep(.el-input__wrapper),
  .inspector-body :deep(.el-select__wrapper) {
    min-height: 44px;
  }
  .canvas-overview {
    display: none;
  }
  .canvas-scroll {
    padding: 12px;
  }
  .palette-groups,
  .inspector-sections {
    --el-collapse-header-height: 44px;
  }
  .canvas-tools {
    --workflow-toolbar-control-size: 44px;
  }
  .designer-header :deep(.el-button--small),
  .palette-list .el-button,
  .node-outline .el-button,
  .canvas-actions .el-button {
    min-height: 44px;
  }
}
@media (max-width: 600px) {
  .designer-view-switch :deep(.el-radio-button__inner) {
    display: inline-flex;
    align-items: center;
    min-height: 44px;
    padding-inline: 6px;
  }
  .approval-summary-actions > .el-button {
    min-block-size: 44px;
  }
}
.approval-summary-hints {
  display: grid;
  gap: 4px;
  margin-top: 6px;
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
  line-height: 1.5;
}
.approval-summary-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}
.approval-summary-actions > .el-button {
  margin: 0;
}
.designer-outdated-alert {
  flex: none;
  margin: 6px var(--app-content-padding, 8px) 0;
}
.designer-outdated-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.approval-summary-variables {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}
.approval-summary-variables__label {
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.approval-summary-variable-chip {
  cursor: pointer;
  user-select: none;
}
.approval-summary-warning {
  margin-top: 8px;
}
.approval-summary-preview {
  margin-top: 12px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-blank);
}
.approval-summary-preview__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--el-border-color-extra-light);
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.approval-summary-preview__title {
  color: var(--el-text-color-primary);
  font-size: var(--el-font-size-base);
  font-weight: 600;
}
</style>
