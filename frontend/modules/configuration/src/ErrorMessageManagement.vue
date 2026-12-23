<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox } from "element-plus";
import { FloatingError, ManagedDialog, ManagementTable, StandardListTemplate, setErrorFeedback, type ManagementColumn } from "@appnexus/ui";

/** 同一版本的简体中文与英文纯文本。 */
export interface ErrorTemplates { zh: string; en: string }
export interface ErrorDraft { version: number; templates: ErrorTemplates }
export interface ErrorRevision { version: number; templates: ErrorTemplates; actor: string; at: string }
export interface ErrorMessageEntry {
  code: string; owner: string; category: string; status: number;
  modules: string[]; categories: string[]; statuses: number[]; parametersKnown: boolean;
  parameters: string[]; draft: ErrorDraft | null; publishedVersion: number | null; history: ErrorRevision[];
}

/** 平台错误文案治理接口契约，由宿主注入第一方 API 实现。 */
export interface ErrorMessageApi {
  list: () => Promise<ErrorMessageEntry[]>;
  read: (code: string) => Promise<ErrorMessageEntry[]>;
  save: (code: string, draft: ErrorDraft) => Promise<ErrorDraft>;
  preview: (code: string, templates: ErrorTemplates) => Promise<ErrorTemplates>;
  publish: (code: string, version: number) => Promise<void>;
  rollback: (code: string, version: number, revision: number) => Promise<void>;
}

/** 平台错误文案在线治理工作区；复用标准列表与统一弹窗，草稿编辑与发布历史由宿主 API 驱动。 */
const props = defineProps<{
  api: ErrorMessageApi;
  errorText: (cause: unknown) => string;
}>();

const { t } = useI18n();
const entries = ref<ErrorMessageEntry[]>([]);
const code = ref("");
const detailVisible = ref(false);
const moduleFilter = ref("");
const categoryFilter = ref("");
const publicationFilter = ref("");
const keyword = ref("");
const modules = computed(() => [...new Set(entries.value.flatMap(entry => entry.modules))].sort());
const categories = computed(() => [...new Set(entries.value.flatMap(entry => entry.categories))].sort());
const publicationState = (entry: ErrorMessageEntry) => entry.publishedVersion != null
  ? "active" : entry.draft == null ? "catalogOnly" : "notPublished";
const filtered = computed(() => {
  const query = keyword.value.trim().toUpperCase();
  return entries.value.filter(entry =>
    (!query || entry.code.includes(query))
    && (!moduleFilter.value || entry.modules.includes(moduleFilter.value))
    && (!categoryFilter.value || entry.categories.includes(categoryFilter.value)
      || (categoryFilter.value === "unknown" && entry.categories.length === 0))
    && (!publicationFilter.value || publicationState(entry) === publicationFilter.value));
});
const catalogColumns = computed<ManagementColumn[]>(() => [
  { key: "code", label: t("errorMessages.code"), minWidth: 250 },
  { key: "modules", label: t("errorMessages.module"), minWidth: 180 },
  { key: "categories", label: t("errorMessages.category"), minWidth: 150 },
  { key: "statuses", label: "HTTP", width: 110 },
  { key: "parameters", label: t("errorMessages.parameters"), minWidth: 135 },
  { key: "publication", label: t("errorMessages.languageRelease"), minWidth: 160 }
]);
function categoryLabel(value: string) {
  const key = "errorMessages.categories." + value;
  const label = t(key);
  return label === key ? value : label;
}
function ownerLabel(value: string) {
  const key = "errorMessages.owners." + value;
  const label = t(key);
  return label === key ? value : label;
}
function labels(values: string[]) {
  return values.length ? values.map(categoryLabel).join(" / ") : t("errorMessages.unknown");
}
/** 将连续 HTTP 状态压缩为区间，保留兜底码适用状态中的间隔。 */
function statusLabel(statuses: number[]) {
  const ranges: { first: number; last: number }[] = [];
  for (const status of [...new Set(statuses)].sort((a, b) => a - b)) {
    const last = ranges.at(-1);
    if (last && last.last + 1 === status) last.last = status;
    else ranges.push({ first: status, last: status });
  }
  return ranges.map(({ first, last }) => first === last ? String(first) : first + "–" + last).join(" / ")
    || t("errorMessages.unknown");
}
function publicationLabel(entry: ErrorMessageEntry) {
  const label = t("errorMessages." + publicationState(entry));
  return entry.publishedVersion == null ? label : label + " · zh-CN / en · v" + entry.publishedVersion;
}
const draft = ref<ErrorTemplates>({ zh: "", en: "" });
const preview = ref<ErrorTemplates>();
const error = ref("");
const busy = ref(false);
const current = computed(() => entries.value.find(entry => entry.code === code.value));
const changed = computed(() => current.value?.draft && (current.value.draft.templates.zh !== draft.value.zh
  || current.value.draft.templates.en !== draft.value.en));
const columns = computed<ManagementColumn[]>(() => [
  { key: "version", prop: "version", label: t("errorMessages.version"), width: 100 },
  { key: "actor", prop: "actor", label: t("errorMessages.actor"), minWidth: 180 },
  { key: "at", prop: "at", label: t("errorMessages.publishedAt"), minWidth: 170 },
  { key: "operations", label: t("errorMessages.actions"), width: 125 }
]);
const publication = computed(() => current.value?.publishedVersion);

function select(next: string) {
  code.value = next;
  const templates = entries.value.find(entry => entry.code === next)?.draft?.templates;
  draft.value = templates ? { ...templates } : { zh: "", en: "" };
  preview.value = undefined;
}

/** 仅在选中错误码时读取完整修订历史。 */
function choose(next: string) {
  if (detailVisible.value || code.value) return;
  return run(async () => {
    await loadSelection(next);
    detailVisible.value = code.value === next;
  });
}

/** 遮罩、Escape 与标题栏关闭共用草稿保护。 */
async function closeDetail() {
  if (busy.value) return;
  if (changed.value) {
    try { await ElMessageBox.confirm(t("errorMessages.confirmDiscard")); }
    catch { return; }
  }
  detailVisible.value = false;
}

async function run(action: () => Promise<void>) {
  if (busy.value) return;
  error.value = "";
  busy.value = true;
  try { await action(); }
  catch (failure) { await setErrorFeedback(error, props.errorText(failure)); }
  finally { busy.value = false; }
}

async function loadSelection(next: string) {
  if (!next) {
    select("");
    return;
  }
  const [detail] = await props.api.read(next);
  if (!detail) {
    select("");
    return;
  }
  const index = entries.value.findIndex(entry => entry.code === next);
  if (index >= 0) entries.value[index] = detail;
  select(next);
}

async function refresh() {
  entries.value = await props.api.list();
  if (detailVisible.value) await loadSelection(code.value);
}

function save() {
  const entry = current.value;
  if (!entry?.draft) return;
  return run(async () => {
    const version = entry.draft?.version;
    if (version === undefined) return;
    entry.draft = await props.api.save(entry.code, { version, templates: { ...draft.value } });
    ElMessage.success(t("errorMessages.saved"));
  });
}

function showPreview() {
  const entry = current.value;
  if (entry) return run(async () => { preview.value = await props.api.preview(entry.code, draft.value); });
}

async function activate(revision?: number) {
  const entry = current.value;
  if (!entry?.draft || busy.value || changed.value) return;
  try { await ElMessageBox.confirm(t(revision === undefined ? "errorMessages.confirmPublish" : "errorMessages.confirmRollback")); }
  catch { return; }
  return run(async () => {
    const version = entry.draft?.version;
    if (version === undefined) return;
    if (changed.value) return;
    if (revision === undefined) await props.api.publish(entry.code, version);
    else await props.api.rollback(entry.code, version, revision);
    await refresh();
    ElMessage.success(t("errorMessages.published"));
  });
}

onMounted(() => run(refresh));
</script>

<template>
  <StandardListTemplate :data-card="false">
    <template #search>
      <el-form inline class="management-filter">
        <el-form-item :label="t('errorMessages.code')">
          <el-input v-model="keyword" clearable />
        </el-form-item>
        <el-form-item :label="t('errorMessages.module')">
          <el-select v-model="moduleFilter" class="min-w-44" clearable>
            <el-option v-for="module in modules" :key="module" :label="module" :value="module" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('errorMessages.category')">
          <el-select v-model="categoryFilter" class="min-w-44" clearable>
            <el-option v-for="item in categories" :key="item" :label="categoryLabel(item)" :value="item" />
            <el-option :label="t('errorMessages.unknown')" value="unknown" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('errorMessages.languageRelease')">
          <el-select v-model="publicationFilter" class="min-w-44" clearable>
            <el-option v-for="state in ['active', 'notPublished', 'catalogOnly']"
              :key="state" :label="t('errorMessages.' + state)" :value="state" />
          </el-select>
        </el-form-item>
      </el-form>
    </template>
    <template #table>
      <ManagementTable :title="t('errorMessages.catalog')" :rows="filtered" :columns="catalogColumns" :total="filtered.length"
        :loading="busy && !detailVisible" :excel-export="false" @refresh="run(refresh)">
        <template #code="{ row }">
          <el-button v-operation="'ErrorMessage.list'" link type="primary" :disabled="busy" @click="choose(row.code)">
            {{ row.code }}
          </el-button>
        </template>
        <template #modules="{ row }">{{ row.modules.join(" / ") }}</template>
        <template #categories="{ row }">{{ labels(row.categories) }}</template>
        <template #statuses="{ row }">{{ statusLabel(row.statuses) }}</template>
        <template #parameters="{ row }">
          {{ row.parameters.join(", ") || t(row.parametersKnown ? "errorMessages.noParameters" : "errorMessages.unknown") }}
        </template>
        <template #publication="{ row }">{{ publicationLabel(row) }}</template>
      </ManagementTable>
    </template>
    <template #feedback>
      <FloatingError v-if="error && !detailVisible" :title="error" />
      <ManagedDialog :model-value="detailVisible" :title="code" :busy="busy"
        @update:model-value="closeDetail" @closed="select('')">
        <FloatingError v-if="error && detailVisible" :title="error" />
        <div v-if="current" class="business-workspace-stack">
          <el-descriptions :column="1">
            <el-descriptions-item :label="t('errorMessages.owner')">{{ ownerLabel(current.owner) }}</el-descriptions-item>
            <el-descriptions-item :label="t('errorMessages.category')">{{ labels(current.categories) }}</el-descriptions-item>
            <el-descriptions-item label="HTTP">{{ statusLabel(current.statuses) }}</el-descriptions-item>
            <el-descriptions-item :label="t('errorMessages.languageRelease')">{{ publicationLabel(current) }}</el-descriptions-item>
          </el-descriptions>
          <el-form v-if="current.draft" label-position="top">
            <el-form-item v-if="current.parameters.length" :label="t('errorMessages.parameters')">
              <el-tag v-for="name in current.parameters" :key="name">{{ "{" + name + "}" }}</el-tag>
            </el-form-item>
            <el-form-item :label="t('errorMessages.chinese')">
              <el-input v-model="draft.zh" type="textarea" maxlength="500" show-word-limit :disabled="busy" />
            </el-form-item>
            <el-form-item :label="t('errorMessages.english')">
              <el-input v-model="draft.en" type="textarea" maxlength="500" show-word-limit :disabled="busy" />
            </el-form-item>
            <el-form-item v-if="preview" :label="t('errorMessages.preview')">
              <el-space direction="vertical" alignment="start">
                <span>{{ preview.zh }}</span><span>{{ preview.en }}</span>
              </el-space>
            </el-form-item>
          </el-form>
          <ManagementTable v-if="current?.draft" :title="t('errorMessages.history')" :rows="current.history" :columns="columns" row-key="version"
            :excel-export="false" embedded :refreshable="!changed" :loading="busy" @refresh="run(refresh)">
            <template #operations="{ row }">
              <el-tag v-if="row.version === publication" type="success">{{ t("errorMessages.active") }}</el-tag>
              <el-button v-else v-operation="'ErrorMessage.rollback'" type="primary" link :disabled="busy || changed"
                @click="activate(Number(row.version))">{{ t("errorMessages.rollback") }}</el-button>
            </template>
          </ManagementTable>
        </div>
        <template v-if="current?.draft" #footer>
          <el-button v-operation="'ErrorMessage.save'" type="primary" :disabled="busy || !changed" @click="save">
            {{ t("errorMessages.save") }}
          </el-button>
          <el-button v-operation="'ErrorMessage.preview'" :disabled="busy" @click="showPreview">
            {{ t("errorMessages.preview") }}
          </el-button>
          <el-button v-operation="'ErrorMessage.publish'" :disabled="busy || changed" @click="activate()">
            {{ t("errorMessages.publish") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>
  </StandardListTemplate>
</template>
