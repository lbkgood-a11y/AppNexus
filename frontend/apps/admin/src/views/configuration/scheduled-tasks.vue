<script setup lang="ts">
import { BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, RecordAuditDetails, type ManagementColumn } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { scheduledTasksApi, type CatalogOption, type InventorySnapshotDetail, type ScheduledPlan, type ScheduledRun } from "@/api/scheduledTasks";
import { requestErrorMessage } from "@/utils/http";
import { masterDataApi } from "@/api/masterData";
import { currentTenant } from "@/utils/tenantContext";

const { locale } = useI18n();
const labels = computed(() => locale.value.startsWith("zh") ? {
  title: "定时任务", name: "名称", target: "执行目标", check: "数据库连接检查", snapshot: "库存日快照", warehouse: "仓库", zone: "计划时区", daily: "每天", dailyTime: "每日时间", snapshotId: "快照编号", snapshotDetail: "查看快照", businessDay: "营业日", observedAt: "采集时间", product: "商品", unit: "单位", onHand: "在库量", pending: "待检量", schedule: "触发规则",
  once: "单次", interval: "固定间隔", minutes: "分钟", start: "起始时间", next: "下次触发",
  enabled: "已启用", paused: "已暂停", status: "状态", actions: "操作", create: "新建", edit: "编辑",
  enable: "启用", pause: "暂停", run: "立即执行", runs: "执行记录", preview: "预览触发",
  save: "保存", none: "无后续触发", invalid: "请填写名称和有效的起始时间", invalidSnapshot: "请填写名称、仓库、时区和每日时间",
  manual: "手动", automatic: "自动", source: "触发来源", scheduledAt: "计划时刻", finishedAt: "完成时刻", result: "结果说明",
  success: "成功", skipped: "已跳过", missed: "超出触发窗口", targetUnavailable: "目录项已停用或已取消开放", accessDenied: "执行授权已失效", prev: "上一页", nextPage: "下一页",
  refresh: "刷新", saved: "已保存", updated: "状态已更新", ran: "任务执行成功",
  created: "创建时间", updatedAt: "修改时间", createdBy: "创建账号", updatedBy: "修改账号"
} : {
  title: "Scheduled tasks", name: "Name", target: "Target", check: "Database connectivity check", snapshot: "Daily inventory snapshot", warehouse: "Warehouse", zone: "Schedule time zone", daily: "Daily", dailyTime: "Daily time", snapshotId: "Snapshot ID", snapshotDetail: "View snapshot", businessDay: "Business date", observedAt: "Observed at", product: "Product", unit: "Unit", onHand: "On hand", pending: "Pending", schedule: "Schedule",
  once: "One-time", interval: "Fixed interval", minutes: "min", start: "Start time", next: "Next trigger",
  enabled: "Enabled", paused: "Paused", status: "Status", actions: "Actions", create: "New", edit: "Edit",
  enable: "Enable", pause: "Pause", run: "Run now", runs: "Run history", preview: "Preview",
  save: "Save", none: "No upcoming trigger", invalid: "Enter a name and a valid start time", invalidSnapshot: "Enter a name, warehouse, time zone and daily time",
  manual: "Manual", automatic: "Automatic", source: "Trigger source", scheduledAt: "Scheduled for", finishedAt: "Finished at", result: "Result details",
  success: "Succeeded", skipped: "Skipped", missed: "Trigger window expired", targetUnavailable: "Catalog entry unavailable", accessDenied: "Execution access denied", prev: "Previous", nextPage: "Next",
  refresh: "Refresh", saved: "Saved", updated: "Status updated", ran: "Task succeeded",
  created: "Created at", updatedAt: "Updated at", createdBy: "Created by", updatedBy: "Updated by"
});

const plans = ref<ScheduledPlan[]>([]);
const runs = ref<ScheduledRun[]>([]);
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
const active = ref<ScheduledPlan>();
const historyPlan = ref<ScheduledPlan>();
const name = ref("");
const start = ref<Date>();
const repeating = ref(false);
const interval = ref(5);
const preview = ref<string[]>();
const snapshotOpen = ref(false);
const snapshot = ref<InventorySnapshotDetail>();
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
  const tenant = currentTenant.value;
  const epoch = ++snapshotEpoch;
  snapshot.value = undefined;
  snapshotError.value = "";
  snapshotBusy.value = true;
  try {
    const detail = await scheduledTasksApi.snapshot(snapshotId.value, snapshotOffset.value);
    if (tenant === currentTenant.value && epoch === snapshotEpoch) snapshot.value = detail;
  } catch (failure) {
    if (tenant === currentTenant.value && epoch === snapshotEpoch) snapshotError.value = requestErrorMessage(failure);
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

const catalogOptions = ref<CatalogOption[]>([]);
const catalogId = ref("");
const catalogBusy = ref(false);
const warehouseId = ref("");
const timeZone = ref("Asia/Shanghai");
const dailyTime = ref("02:00");
const warehouses = ref<{id:string; name:string}[]>([]);
const warehouseBusy = ref(false);
let warehouseEpoch = 0;
const snapshotTarget = computed(() => (catalogOptions.value.find(option => option.id === catalogId.value)?.targetKey
  ?? (catalogId.value === active.value?.definition.catalogId ? active.value?.targetKey : undefined)) === "inventory.daily-snapshot");
const zones = Array.from(new Set(["Asia/Shanghai", "UTC", ...(Intl.supportedValuesOf?.("timeZone") ?? [])])).sort();

async function searchWarehouses(keyword: string) {
  const tenant = currentTenant.value;
  const epoch = ++warehouseEpoch;
  warehouseBusy.value = true;
  try {
    const { rows } = await masterDataApi.list("warehouse", {keyword, enabled: true, page: 1, size: 20});
    if (tenant === currentTenant.value && epoch === warehouseEpoch) warehouses.value = rows;
  } catch (failure) {
    if (tenant === currentTenant.value && epoch === warehouseEpoch) formError.value = requestErrorMessage(failure);
  } finally {
    if (epoch === warehouseEpoch) warehouseBusy.value = false;
  }
}

watch(snapshotTarget, activeTarget => {
  if (activeTarget) void searchWarehouses("");
});

function catalogLabel(option: CatalogOption) {
  return locale.value.startsWith("zh") ? option.nameZh : option.nameEn;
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
  const tenant = currentTenant.value;
  const version = ++loadVersion;
  error.value = "";
  if (!tenant) return;
  busy.value = true;
  try {
    const rows = await scheduledTasksApi.list(offset.value);
    if (version === loadVersion && tenant === currentTenant.value) plans.value = rows;
  } catch (failure) {
    if (version === loadVersion && tenant === currentTenant.value) error.value = requestErrorMessage(failure);
  } finally {
    if (version === loadVersion) busy.value = false;
  }
}

watch(currentTenant, () => {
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

async function openEdit(plan?: ScheduledPlan) {
  const tenant = currentTenant.value;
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
    const options = await scheduledTasksApi.catalogOptions();
    if (tenant === currentTenant.value) catalogOptions.value = options;
  } catch (failure) {
    if (tenant === currentTenant.value) formError.value = requestErrorMessage(failure);
  } finally {
    if (tenant === currentTenant.value) catalogBusy.value = false;
  }
}

watch([start, repeating, interval, catalogId, warehouseId, timeZone, dailyTime], () => { preview.value = undefined; });

async function submit(previewOnly: boolean) {
  const tenant = currentTenant.value;
  const time = start.value;
  if (!name.value.trim() || (snapshotTarget.value
      ? !warehouseId.value || !timeZone.value || !dailyTime.value
      : !time || !Number.isFinite(time.getTime()))) {
    formError.value = snapshotTarget.value ? labels.value.invalidSnapshot : labels.value.invalid;
    return;
  }
  const definition = {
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
      const result = await scheduledTasksApi.preview(definition);
      if (tenant === currentTenant.value) preview.value = result;
      return;
    }
    if (active.value) await scheduledTasksApi.update(active.value.id, active.value.revision, definition);
    else await scheduledTasksApi.create(definition);
    if (tenant !== currentTenant.value) return;
    editor.value = false;
    ElMessage.success(labels.value.saved);
    offset.value = 0;
    await load();
  } catch (failure) {
    if (tenant === currentTenant.value) formError.value = requestErrorMessage(failure);
  } finally {
    saving.value = false;
  }
}

async function loadHistory() {
  const version = ++historyVersion;
  const tenant = currentTenant.value;
  const plan = historyPlan.value;
  if (!plan) return;
  historyError.value = "";
  historyBusy.value = true;
  try {
    const result = await scheduledTasksApi.runs(plan.id, runOffset.value);
    if (version === historyVersion && tenant === currentTenant.value) runs.value = result;
  } catch (failure) {
    if (version === historyVersion && tenant === currentTenant.value) historyError.value = requestErrorMessage(failure);
  } finally {
    if (version === historyVersion) historyBusy.value = false;
  }
}

function showHistory(plan: ScheduledPlan) {
  historyPlan.value = plan;
  runOffset.value = 0;
  runs.value = [];
  historyOpen.value = true;
  void loadHistory();
}

async function change(plan: ScheduledPlan, run: boolean) {
  const tenant = currentTenant.value;
  busy.value = true;
  error.value = "";
  try {
    if (run) {
      const key = runKeys.get(plan.id) ?? crypto.randomUUID();
      runKeys.set(plan.id, key);
      await scheduledTasksApi.run(plan.id, key);
      if (tenant !== currentTenant.value) return;
      runKeys.delete(plan.id);
      ElMessage.success(labels.value.ran);
      showHistory(plan);
    } else {
      await scheduledTasksApi.enable(plan.id, plan.revision, !plan.enabled);
      if (tenant !== currentTenant.value) return;
      ElMessage.success(labels.value.updated);
      await load();
    }
  } catch (failure) {
    if (tenant === currentTenant.value) error.value = requestErrorMessage(failure);
  } finally {
    if (tenant === currentTenant.value) busy.value = false;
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
        <el-descriptions v-if="active" :column="1">
          <el-descriptions-item :label="labels.created">{{ date(active.createdAt) }}</el-descriptions-item>
          <el-descriptions-item :label="labels.createdBy">{{ active.createdBy ?? "—" }}</el-descriptions-item>
          <el-descriptions-item :label="labels.updatedAt">{{ date(active.updatedAt) }}</el-descriptions-item>
          <el-descriptions-item :label="labels.updatedBy">{{ active.updatedBy ?? "—" }}</el-descriptions-item>
        </el-descriptions>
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
