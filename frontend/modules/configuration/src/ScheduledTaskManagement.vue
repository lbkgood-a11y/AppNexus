<script setup lang="ts">
import { BusinessWorkspace, FloatingError, localizedText, ManagedDialog, ManagementTable, RecordAuditDetails, type ManagementColumn, type RecordAudit } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";

/** UTC 分钟锚点及固定间隔。间隔为 0 时只自动执行一次。 */
export interface ScheduledTaskDefinition {
  name: string;
  startsAt: string | null;
  intervalMinutes: number;
  catalogId?: string | null;
  warehouseId?: string | null;
  timeZone?: string | null;
  dailyTime?: string | null;
}

/** 服务端计划，编辑和启停需携带最后读取的修订号。 */
export interface ScheduledTaskPlan {
  id: string;
  definition: ScheduledTaskDefinition;
  enabled: boolean;
  revision: number;
  targetKey: string;
  nextTriggerAt: string | null;
  createdBy: string | null;
  createdAt: string;
  updatedBy: string | null;
  updatedAt: string;
  audit?: RecordAudit;
}

/** 持久化执行摘要，自动执行没有发起账号。 */
export interface ScheduledTaskRun {
  id: string;
  triggerSource: "MANUAL" | "SCHEDULE";
  status: "SUCCEEDED" | "SKIPPED";
  scheduledAt: string | null;
  startedAt: string | null;
  finishedAt: string;
  failureCode: string | null;
  snapshotId?: string | null;
}

/** 当前租户已获开放且已接通执行器的任务目录项。 */
export interface ScheduledTaskCatalogOption {
  id: string;
  nameZh: string;
  nameEn: string;
  targetKey: string;
}

/** 已授权的快照详情，数量以十进制文本保留仓储精度。 */
export interface ScheduledInventorySnapshotDetail {
  id: string;
  warehouseId: string;
  warehouseName: string;
  businessDate: string;
  observedAt: string;
  audit?: RecordAudit;
  hasMore: boolean;
  lines: { productId: string; productName: string; unitId: string; unitName: string; onHand: string; pending: string }[];
}

/** 租户定时任务计划与执行记录接口契约，由宿主注入真实 HTTP 与主数据查询。 */
export interface ScheduledTaskManagementApi {
  snapshot: (id: string, offset: number) => Promise<ScheduledInventorySnapshotDetail>;
  catalogOptions: () => Promise<ScheduledTaskCatalogOption[]>;
  list: (offset: number) => Promise<ScheduledTaskPlan[]>;
  create: (definition: ScheduledTaskDefinition) => Promise<ScheduledTaskPlan>;
  update: (id: string, revision: number, definition: ScheduledTaskDefinition) => Promise<ScheduledTaskPlan>;
  enable: (id: string, revision: number, enabled: boolean) => Promise<ScheduledTaskPlan>;
  preview: (definition: ScheduledTaskDefinition) => Promise<string[]>;
  runs: (planId: string, offset: number) => Promise<ScheduledTaskRun[]>;
  run: (planId: string, idempotencyKey: string) => Promise<unknown>;
  searchWarehouses: (keyword: string) => Promise<{ id: string; name: string }[]>;
}

/** 租户定时任务工作区；切换租户立即清空草稿并丢弃过期请求响应。 */
const props = defineProps<{
  api: ScheduledTaskManagementApi;
  tenantKey: string;
  errorText: (cause: unknown) => string;
}>();

const { t, locale } = useI18n();
const labels = computed(() => ({
  title: t("scheduledTasks.title"), name: t("scheduledTasks.name"), target: t("scheduledTasks.target"),
  check: t("scheduledTasks.check"), snapshot: t("scheduledTasks.snapshot"), warehouse: t("scheduledTasks.warehouse"),
  zone: t("scheduledTasks.zone"), daily: t("scheduledTasks.daily"), dailyTime: t("scheduledTasks.dailyTime"),
  snapshotId: t("scheduledTasks.snapshotId"), snapshotDetail: t("scheduledTasks.snapshotDetail"),
  businessDay: t("scheduledTasks.businessDay"), observedAt: t("scheduledTasks.observedAt"),
  product: t("scheduledTasks.product"), unit: t("scheduledTasks.unit"), onHand: t("scheduledTasks.onHand"),
  pending: t("scheduledTasks.pending"), schedule: t("scheduledTasks.schedule"), once: t("scheduledTasks.once"),
  interval: t("scheduledTasks.interval"), minutes: t("scheduledTasks.minutes"), start: t("scheduledTasks.start"),
  next: t("scheduledTasks.next"), enabled: t("scheduledTasks.enabled"), paused: t("scheduledTasks.paused"),
  status: t("scheduledTasks.status"), actions: t("scheduledTasks.actions"), create: t("scheduledTasks.create"),
  edit: t("scheduledTasks.edit"), enable: t("scheduledTasks.enable"), pause: t("scheduledTasks.pause"),
  run: t("scheduledTasks.run"), runs: t("scheduledTasks.runs"), preview: t("scheduledTasks.preview"),
  save: t("scheduledTasks.save"), none: t("scheduledTasks.none"), invalid: t("scheduledTasks.invalid"),
  invalidSnapshot: t("scheduledTasks.invalidSnapshot"), manual: t("scheduledTasks.manual"),
  automatic: t("scheduledTasks.automatic"), source: t("scheduledTasks.source"), scheduledAt: t("scheduledTasks.scheduledAt"),
  finishedAt: t("scheduledTasks.finishedAt"), result: t("scheduledTasks.result"), success: t("scheduledTasks.success"),
  skipped: t("scheduledTasks.skipped"), missed: t("scheduledTasks.missed"), targetUnavailable: t("scheduledTasks.targetUnavailable"),
  accessDenied: t("scheduledTasks.accessDenied"), prev: t("scheduledTasks.prev"), nextPage: t("scheduledTasks.nextPage"),
  refresh: t("scheduledTasks.refresh"), saved: t("scheduledTasks.saved"), updated: t("scheduledTasks.updated"),
  ran: t("scheduledTasks.ran")
}));

const plans = ref<ScheduledTaskPlan[]>([]);
const runs = ref<ScheduledTaskRun[]>([]);
const offset = ref(0);
const runOffset = ref(0);
const busy = ref(false);
const saving = ref(false);
const historyBusy = ref(false);
const error = ref("");
const formError = ref("");
const historyError = ref("");
const editor = ref(false);
const historyOpen = ref(false);
const active = ref<ScheduledTaskPlan>();
const activeAudit = computed(() => active.value ? (active.value.audit ?? {
  createdBy: active.value.createdBy,
  createdAt: active.value.createdAt,
  updatedBy: active.value.updatedBy,
  updatedAt: active.value.updatedAt
}) : undefined);
const historyPlan = ref<ScheduledTaskPlan>();
const name = ref("");
const start = ref<Date>();
const repeating = ref(false);
const interval = ref(5);
const preview = ref<string[]>();
const snapshotOpen = ref(false);
const snapshot = ref<ScheduledInventorySnapshotDetail>();
const snapshotId = ref("");
const snapshotOffset = ref(0);
const snapshotBusy = ref(false);
const snapshotError = ref("");
let snapshotEpoch = 0;
const snapshotLines = computed(() => snapshot.value?.lines.map(row => ({ ...row, id: row.productId + "/" + row.unitId })) ?? []);
const snapshotColumns = computed<ManagementColumn[]>(() => [
  { key: "productName", label: labels.value.product, prop: "productName" },
  { key: "unitName", label: labels.value.unit, prop: "unitName" },
  { key: "onHand", label: labels.value.onHand, prop: "onHand" },
  { key: "pending", label: labels.value.pending, prop: "pending" }
]);

async function loadSnapshot() {
  const tenant = props.tenantKey;
  const epoch = ++snapshotEpoch;
  snapshot.value = undefined;
  snapshotError.value = "";
  snapshotBusy.value = true;
  try {
    const detail = await props.api.snapshot(snapshotId.value, snapshotOffset.value);
    if (tenant === props.tenantKey && epoch === snapshotEpoch) snapshot.value = detail;
  } catch (failure) {
    if (tenant === props.tenantKey && epoch === snapshotEpoch) snapshotError.value = props.errorText(failure);
  } finally {
    if (epoch === snapshotEpoch) snapshotBusy.value = false;
  }
}

function openSnapshot(id: string) {
  snapshotId.value = id;
  snapshotOffset.value = 0;
  snapshotOpen.value = true;
  void loadSnapshot();
}

const catalogOptions = ref<ScheduledTaskCatalogOption[]>([]);
const catalogId = ref("");
const catalogBusy = ref(false);
const warehouseId = ref("");
const timeZone = ref("Asia/Shanghai");
const dailyTime = ref("02:00");
const warehouses = ref<{ id: string; name: string }[]>([]);
const warehouseBusy = ref(false);
let warehouseEpoch = 0;
const snapshotTarget = computed(() => (catalogOptions.value.find(option => option.id === catalogId.value)?.targetKey
  ?? (catalogId.value === active.value?.definition.catalogId ? active.value?.targetKey : undefined)) === "inventory.daily-snapshot");
const zones = Array.from(new Set(["Asia/Shanghai", "UTC", ...(Intl.supportedValuesOf?.("timeZone") ?? [])])).sort();

async function searchWarehouses(keyword: string) {
  const tenant = props.tenantKey;
  const epoch = ++warehouseEpoch;
  warehouseBusy.value = true;
  try {
    const rows = await props.api.searchWarehouses(keyword);
    if (tenant === props.tenantKey && epoch === warehouseEpoch) warehouses.value = rows;
  } catch (failure) {
    if (tenant === props.tenantKey && epoch === warehouseEpoch) formError.value = props.errorText(failure);
  } finally {
    if (epoch === warehouseEpoch) warehouseBusy.value = false;
  }
}

watch(snapshotTarget, activeTarget => {
  if (activeTarget) void searchWarehouses("");
});

function catalogLabel(option: ScheduledTaskCatalogOption) {
  return localizedText(locale.value, option.nameZh, option.nameEn);
}
const runKeys = new Map<string, string>();
let loadVersion = 0;
let historyVersion = 0;

const columns = computed<ManagementColumn[]>(() => [
  { key: "name", label: labels.value.name, minWidth: 150 },
  { key: "target", label: labels.value.target, minWidth: 150 },
  { key: "schedule", label: labels.value.schedule, minWidth: 130 },
  { key: "next", label: labels.value.next, minWidth: 175 },
  { key: "status", label: labels.value.status, minWidth: 95 },
  { key: "operations", label: labels.value.actions, minWidth: 240 }
]);

const runColumns = computed<ManagementColumn[]>(() => [
  { key: "source", label: labels.value.source, minWidth: 100 },
  { key: "status", label: labels.value.status, minWidth: 110 },
  { key: "scheduledAt", label: labels.value.scheduledAt, minWidth: 155 },
  { key: "finishedAt", label: labels.value.finishedAt, minWidth: 155 },
  { key: "result", label: labels.value.result, minWidth: 120 }
]);
function date(value: string | null, zone?: string | null) {
  return value ? new Date(value).toLocaleString(locale.value, zone ? { timeZone: zone } : undefined) : "—";
}

/** 同一页面仅采用最后一次请求返回值，切换租户立即清空旧数据。 */
async function load() {
  const tenant = props.tenantKey;
  const version = ++loadVersion;
  error.value = "";
  if (!tenant) return;
  busy.value = true;
  try {
    const rows = await props.api.list(offset.value);
    if (version === loadVersion && tenant === props.tenantKey) plans.value = rows;
  } catch (failure) {
    if (version === loadVersion && tenant === props.tenantKey) error.value = props.errorText(failure);
  } finally {
    if (version === loadVersion) busy.value = false;
  }
}

watch(() => props.tenantKey, () => {
  plans.value = [];
  runs.value = [];
  editor.value = false;
  historyOpen.value = false;
  snapshotOpen.value = false;
  snapshot.value = undefined;
  runKeys.clear();
  catalogOptions.value = [];
  catalogId.value = "";
  offset.value = 0;
  void load();
}, { immediate: true });

async function openEdit(plan?: ScheduledTaskPlan) {
  const tenant = props.tenantKey;
  catalogId.value = plan?.definition.catalogId ?? "";
  catalogOptions.value = [];
  catalogBusy.value = true;
  active.value = plan;
  name.value = plan?.definition.name ?? "";
  start.value = plan?.definition.startsAt ? new Date(plan.definition.startsAt) : undefined;
  warehouseId.value = plan?.definition.warehouseId ?? "";
  timeZone.value = plan?.definition.timeZone ?? "Asia/Shanghai";
  dailyTime.value = plan?.definition.dailyTime ?? "02:00";
  repeating.value = Boolean(plan?.definition.intervalMinutes);
  interval.value = plan?.definition.intervalMinutes || 5;
  preview.value = undefined;
  formError.value = "";
  editor.value = true;
  try {
    const options = await props.api.catalogOptions();
    if (tenant === props.tenantKey) catalogOptions.value = options;
  } catch (failure) {
    if (tenant === props.tenantKey) formError.value = props.errorText(failure);
  } finally {
    if (tenant === props.tenantKey) catalogBusy.value = false;
  }
}

watch([start, repeating, interval, catalogId, warehouseId, timeZone, dailyTime], () => { preview.value = undefined; });

async function submit(previewOnly: boolean) {
  const tenant = props.tenantKey;
  const time = start.value;
  if (!name.value.trim() || (snapshotTarget.value
      ? !warehouseId.value || !timeZone.value || !dailyTime.value
      : !time || !Number.isFinite(time.getTime()))) {
    formError.value = snapshotTarget.value ? labels.value.invalidSnapshot : labels.value.invalid;
    return;
  }
  const definition: ScheduledTaskDefinition = {
    name: name.value.trim(),
    startsAt: !snapshotTarget.value && time ? new Date(Math.floor(time.getTime() / 60000) * 60000).toISOString() : null,
    intervalMinutes: !snapshotTarget.value && repeating.value ? interval.value : 0,
    catalogId: catalogId.value || null,
    warehouseId: snapshotTarget.value ? warehouseId.value : null,
    timeZone: snapshotTarget.value ? timeZone.value : null,
    dailyTime: snapshotTarget.value ? dailyTime.value : null
  };
  saving.value = true;
  formError.value = "";
  try {
    if (previewOnly) {
      const result = await props.api.preview(definition);
      if (tenant === props.tenantKey) preview.value = result;
      return;
    }
    if (active.value) await props.api.update(active.value.id, active.value.revision, definition);
    else await props.api.create(definition);
    if (tenant !== props.tenantKey) return;
    editor.value = false;
    ElMessage.success(labels.value.saved);
    offset.value = 0;
    await load();
  } catch (failure) {
    if (tenant === props.tenantKey) formError.value = props.errorText(failure);
  } finally {
    saving.value = false;
  }
}

async function loadHistory() {
  const version = ++historyVersion;
  const tenant = props.tenantKey;
  const plan = historyPlan.value;
  if (!plan) return;
  historyError.value = "";
  historyBusy.value = true;
  try {
    const result = await props.api.runs(plan.id, runOffset.value);
    if (version === historyVersion && tenant === props.tenantKey) runs.value = result;
  } catch (failure) {
    if (version === historyVersion && tenant === props.tenantKey) historyError.value = props.errorText(failure);
  } finally {
    if (version === historyVersion) historyBusy.value = false;
  }
}

function showHistory(plan: ScheduledTaskPlan) {
  historyPlan.value = plan;
  runOffset.value = 0;
  runs.value = [];
  historyOpen.value = true;
  void loadHistory();
}

async function change(plan: ScheduledTaskPlan, run: boolean) {
  const tenant = props.tenantKey;
  busy.value = true;
  error.value = "";
  try {
    if (run) {
      const key = runKeys.get(plan.id) ?? crypto.randomUUID();
      runKeys.set(plan.id, key);
      await props.api.run(plan.id, key);
      if (tenant !== props.tenantKey) return;
      runKeys.delete(plan.id);
      ElMessage.success(labels.value.ran);
      showHistory(plan);
    } else {
      await props.api.enable(plan.id, plan.revision, !plan.enabled);
      if (tenant !== props.tenantKey) return;
      ElMessage.success(labels.value.updated);
      await load();
    }
  } catch (failure) {
    if (tenant === props.tenantKey) error.value = props.errorText(failure);
  } finally {
    if (tenant === props.tenantKey) busy.value = false;
  }
}
</script>

<template>
  <BusinessWorkspace :title="labels.title">
    <template #feedback><FloatingError :title="error" /></template>
    <template #data>
      <ManagementTable :title="labels.title" :rows="plans" :columns="columns" :loading="busy"
        :excel-export="false" row-key="id" embedded @refresh="load">
        <template #actions>
          <el-button v-operation="'ScheduledTaskPlan.create'" type="primary" :disabled="busy" @click="openEdit()">{{ labels.create }}</el-button>
        </template>
        <template #name="{ row }">{{ row.definition.name }}</template>
        <template #target="{ row }">{{ row.targetKey === 'inventory.daily-snapshot' ? labels.snapshot : labels.check }}</template>
        <template #schedule="{ row }">{{ row.definition.dailyTime ? labels.daily + ' ' + row.definition.dailyTime + ' · ' + row.definition.timeZone : row.definition.intervalMinutes ? row.definition.intervalMinutes + ' ' + labels.minutes : labels.once }}</template>
        <template #next="{ row }">{{ date(row.nextTriggerAt, row.definition.timeZone) }}</template>
        <template #status="{ row }">
          <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'" effect="plain">{{ row.enabled ? labels.enabled : labels.paused }}</el-tag>
        </template>
        <template #operations="{ row }">
          <el-button v-operation="'ScheduledTaskPlan.update'" link type="primary" :disabled="busy" @click="openEdit(row)">{{ labels.edit }}</el-button>
          <el-button v-operation="'ScheduledTaskPlan.enable'" link type="primary" :disabled="busy" @click="change(row, false)">{{ row.enabled ? labels.pause : labels.enable }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.run'" link type="primary" :disabled="busy" @click="change(row, true)">{{ labels.run }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.list'" link type="primary" @click="showHistory(row)">{{ labels.runs }}</el-button>
        </template>
        <template #pagination>
          <el-button v-operation="'ScheduledTaskPlan.list'" :disabled="offset === 0 || busy" @click="offset -= 50; load()">{{ labels.prev }}</el-button>
          <el-button v-operation="'ScheduledTaskPlan.list'" :disabled="plans.length < 50 || busy" @click="offset += 50; load()">{{ labels.nextPage }}</el-button>
        </template>
      </ManagementTable>
      <ManagedDialog v-model="editor" :title="active ? labels.edit : labels.create" :busy="saving" width="min(560px, 94vw)">
        <FloatingError :title="formError" />
        <el-form label-position="top" @submit.prevent>
          <el-form-item :label="labels.name" required><el-input v-model="name" maxlength="120" /></el-form-item>
          <el-form-item :label="labels.target">
            <el-select v-model="catalogId" :loading="catalogBusy" :disabled="catalogBusy || saving">
              <el-option value="" :label="labels.check" />
              <el-option v-if="catalogId && !catalogOptions.some(option => option.id === catalogId)"
                :value="catalogId" :label="labels.targetUnavailable" disabled />
              <el-option v-for="option in catalogOptions" :key="option.id" :value="option.id" :label="catalogLabel(option)" />
            </el-select>
          </el-form-item>
          <template v-if="snapshotTarget">
            <el-form-item :label="labels.warehouse" required>
              <el-select v-model="warehouseId" filterable remote :remote-method="searchWarehouses" :loading="warehouseBusy">
                <el-option v-if="warehouseId && !warehouses.some(row => row.id === warehouseId)"
                  :value="warehouseId" :label="warehouseId" />
                <el-option v-for="row in warehouses" :key="row.id" :value="row.id" :label="row.name" />
              </el-select>
            </el-form-item>
            <el-form-item :label="labels.zone" required>
              <el-select v-model="timeZone" filterable>
                <el-option v-for="zone in zones" :key="zone" :label="zone" :value="zone" />
              </el-select>
            </el-form-item>
            <el-form-item :label="labels.dailyTime" required>
              <el-time-picker v-model="dailyTime" format="HH:mm" value-format="HH:mm" />
            </el-form-item>
          </template>
          <el-form-item v-if="!snapshotTarget" :label="labels.schedule">
            <el-select v-model="repeating">
              <el-option :value="false" :label="labels.once" />
              <el-option :value="true" :label="labels.interval" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="!snapshotTarget" :label="labels.start" required><el-date-picker v-model="start" type="datetime" format="YYYY-MM-DD HH:mm" time-format="HH:mm" /></el-form-item>
          <el-form-item v-if="!snapshotTarget && repeating" :label="labels.minutes" required><el-input-number v-model="interval" :min="1" :max="525600" :precision="0" /></el-form-item>
          <el-form-item v-if="preview" :label="labels.preview">
            {{ preview.length ? preview.map(value => date(value, snapshotTarget ? timeZone : undefined)).join(" · ") : labels.none }}
          </el-form-item>
        </el-form>
        <RecordAuditDetails v-if="activeAudit" :audit="activeAudit" inline />
        <template #footer>
          <el-button v-operation="'ScheduledTaskPlan.preview'" :disabled="saving" @click="submit(true)">{{ labels.preview }}</el-button>
          <el-button v-if="active" v-operation="'ScheduledTaskPlan.update'" type="primary" :loading="saving" @click="submit(false)">{{ labels.save }}</el-button>
          <el-button v-else v-operation="'ScheduledTaskPlan.create'" type="primary" :loading="saving" @click="submit(false)">{{ labels.save }}</el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog v-if="historyOpen" v-model="historyOpen" :title="labels.runs" width="min(800px, 95vw)">
        <FloatingError :title="historyError" />
        <ManagementTable :title="labels.runs" :rows="runs" :columns="runColumns" :loading="historyBusy"
          :paginate-locally="false" :excel-export="false" row-key="id" heading-level="h2" readonly-view embedded>
          <template #source="{ row }">{{ row.triggerSource === 'MANUAL' ? labels.manual : labels.automatic }}</template>
          <template #status="{ row }">
            <el-tag class="app-status-tag" :type="row.status === 'SUCCEEDED' ? 'success' : 'info'" effect="plain">{{ row.status === 'SUCCEEDED' ? labels.success : labels.skipped }}</el-tag>
          </template>
          <template #scheduledAt="{ row }">{{ date(row.scheduledAt) }}</template>
          <template #finishedAt="{ row }">{{ date(row.finishedAt) }}</template>
          <template #result="{ row }">
            <template v-if="row.snapshotId">
              <el-button v-operation="'BulkWarehouseStockBalance.read_daily_snapshot'" link type="primary"
                :title="row.snapshotId" @click="openSnapshot(row.snapshotId)">{{ labels.snapshotDetail }}</el-button>
            </template>
            <template v-else>{{ row.failureCode === 'MISSED_WINDOW' ? labels.missed : row.failureCode === 'CATALOG_UNAVAILABLE'
              ? labels.targetUnavailable : row.failureCode === 'TARGET_ACCESS_DENIED' ? labels.accessDenied : '—' }}</template>
          </template>
        </ManagementTable>
        <template #footer>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy" @click="loadHistory">{{ labels.refresh }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy || runOffset === 0" @click="runOffset -= 50; loadHistory()">{{ labels.prev }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy || runs.length < 50" @click="runOffset += 50; loadHistory()">{{ labels.nextPage }}</el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog v-if="snapshotOpen" v-model="snapshotOpen" :title="labels.snapshot"
        width="min(900px, 95vw)" :busy="snapshotBusy">
        <FloatingError :title="snapshotError" />
        <el-skeleton v-if="snapshotBusy" :rows="3" animated />
        <div v-if="snapshot" class="business-workspace-stack">
          <el-descriptions :column="1">
            <el-descriptions-item :label="labels.warehouse">{{ snapshot.warehouseName }}</el-descriptions-item>
            <el-descriptions-item :label="labels.businessDay">{{ snapshot.businessDate }}</el-descriptions-item>
            <el-descriptions-item :label="labels.observedAt">{{ date(snapshot.observedAt) }}</el-descriptions-item>
          </el-descriptions>
          <ManagementTable :title="labels.snapshot" :rows="snapshotLines" :columns="snapshotColumns"
            :excel-export="false" :paginate-locally="false" row-key="id" heading-level="h2" readonly-view embedded>
            <template #pagination>
              <el-button v-operation="'BulkWarehouseStockBalance.read_daily_snapshot'" :disabled="snapshotOffset === 0"
                @click="snapshotOffset -= 50; loadSnapshot()">{{ labels.prev }}</el-button>
              <el-button v-operation="'BulkWarehouseStockBalance.read_daily_snapshot'" :disabled="!snapshot.hasMore"
                @click="snapshotOffset += 50; loadSnapshot()">{{ labels.nextPage }}</el-button>
            </template>
          </ManagementTable>
          <RecordAuditDetails v-if="snapshot.audit" :audit="snapshot.audit" inline />
        </div>
      </ManagedDialog>
    </template>
  </BusinessWorkspace>
</template>
