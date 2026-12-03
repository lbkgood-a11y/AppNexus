<script setup lang="ts">
import { BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, type ManagementColumn } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { scheduledTasksApi, type ScheduledPlan, type ScheduledRun } from "@/api/scheduledTasks";
import { requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";

const { locale } = useI18n();
const labels = computed(() => locale.value.startsWith("zh") ? {
  title: "定时任务", name: "名称", target: "执行目标", check: "数据库连接检查", schedule: "触发规则",
  once: "单次", interval: "固定间隔", minutes: "分钟", start: "起始时间", next: "下次触发",
  enabled: "已启用", paused: "已暂停", status: "状态", actions: "操作", create: "新建", edit: "编辑",
  enable: "启用", pause: "暂停", run: "立即执行", runs: "执行记录", preview: "预览触发",
  save: "保存", none: "无后续触发", invalid: "请填写名称和有效的起始时间",
  manual: "手动", automatic: "自动", source: "触发来源", scheduledAt: "计划时刻", finishedAt: "完成时刻", result: "结果说明",
  success: "成功", skipped: "已跳过", missed: "超出触发窗口", prev: "上一页", nextPage: "下一页",
  refresh: "刷新", saved: "已保存", updated: "状态已更新", ran: "任务执行成功",
  created: "创建时间", updatedAt: "修改时间", createdBy: "创建账号", updatedBy: "修改账号"
} : {
  title: "Scheduled tasks", name: "Name", target: "Target", check: "Database connectivity check", schedule: "Schedule",
  once: "One-time", interval: "Fixed interval", minutes: "min", start: "Start time", next: "Next trigger",
  enabled: "Enabled", paused: "Paused", status: "Status", actions: "Actions", create: "New", edit: "Edit",
  enable: "Enable", pause: "Pause", run: "Run now", runs: "Run history", preview: "Preview",
  save: "Save", none: "No upcoming trigger", invalid: "Enter a name and a valid start time",
  manual: "Manual", automatic: "Automatic", source: "Trigger source", scheduledAt: "Scheduled for", finishedAt: "Finished at", result: "Result details",
  success: "Succeeded", skipped: "Skipped", missed: "Trigger window expired", prev: "Previous", nextPage: "Next",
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
function date(value: string | null) {
  return value ? new Date(value).toLocaleString(locale.value) : "—";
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
  runKeys.clear();
  offset.value = 0;
  void load();
}, { immediate: true });

function openEdit(plan?: ScheduledPlan) {
  active.value = plan;
  name.value = plan?.definition.name ?? "";
  start.value = plan ? new Date(plan.definition.startsAt) : undefined;
  repeating.value = Boolean(plan?.definition.intervalMinutes);
  interval.value = plan?.definition.intervalMinutes || 5;
  preview.value = undefined;
  formError.value = "";
  editor.value = true;
}

watch([start, repeating, interval], () => { preview.value = undefined; });

async function submit(previewOnly: boolean) {
  const tenant = currentTenant.value;
  const time = start.value;
  if (!name.value.trim() || !time || !Number.isFinite(time.getTime())) {
    formError.value = labels.value.invalid;
    return;
  }
  const definition = {
    name: name.value.trim(), startsAt: new Date(Math.floor(time.getTime() / 60000) * 60000).toISOString(),
    intervalMinutes: repeating.value ? interval.value : 0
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
        <template #target>{{ labels.check }}</template>
        <template #schedule="{ row }">{{ row.definition.intervalMinutes ? row.definition.intervalMinutes + ' ' + labels.minutes : labels.once }}</template>
        <template #next="{ row }">{{ date(row.nextTriggerAt) }}</template>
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
          <el-form-item :label="labels.target"><el-input :model-value="labels.check" readonly /></el-form-item>
          <el-form-item :label="labels.schedule">
            <el-select v-model="repeating">
              <el-option :value="false" :label="labels.once" />
              <el-option :value="true" :label="labels.interval" />
            </el-select>
          </el-form-item>
          <el-form-item :label="labels.start" required><el-date-picker v-model="start" type="datetime" format="YYYY-MM-DD HH:mm" time-format="HH:mm" /></el-form-item>
          <el-form-item v-if="repeating" :label="labels.minutes" required><el-input-number v-model="interval" :min="1" :max="525600" :precision="0" /></el-form-item>
          <el-form-item v-if="preview" :label="labels.preview">
            {{ preview.length ? preview.map(date).join(" · ") : labels.none }}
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
          <template #result="{ row }">{{ row.failureCode === 'MISSED_WINDOW' ? labels.missed : '—' }}</template>
        </ManagementTable>
        <template #footer>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy" @click="loadHistory">{{ labels.refresh }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy || runOffset === 0" @click="runOffset -= 50; loadHistory()">{{ labels.prev }}</el-button>
          <el-button v-operation="'ScheduledTaskExecution.list'" :disabled="historyBusy || runs.length < 50" @click="runOffset += 50; loadHistory()">{{ labels.nextPage }}</el-button>
        </template>
      </ManagedDialog>
    </template>
  </BusinessWorkspace>
</template>
