<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox } from "element-plus";
import { AppPagination, BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, RecordAuditDetails, type RecordAudit } from "@appnexus/ui";

/** 入库品类模板配置策略。 */
export type InboundTemplateProfile = "QUALITY_DEDUCTION" | "SAMPLED_BULK" | "STEEL_LPN";
export type InboundTemplateMetric = { code: string; unit: string; minimum: string; maximum: string; acceptMinimum: string; acceptMaximum: string };
export type InboundTemplateRule = { metric: string; baseline: string; multiplier: string };
export type InboundTemplateDefinition = {
  noticeProductIds: string[];
  qualityMetrics?: Record<string, Omit<InboundTemplateMetric, "code">>;
  deductionFormula?: { version: string; moisture: InboundTemplateRule; impurity: InboundTemplateRule };
  maxVarianceRatio?: string;
  requireBothWeights?: boolean;
};
export type InboundTemplateDraft = { code: string; version: number; profile: InboundTemplateProfile; definition: InboundTemplateDefinition };
export type InboundTemplateRecord = { id: string; rowVersion: number; status: string; draft: InboundTemplateDraft; audit?: RecordAudit };

/** 入库品类模板接口契约，由宿主注入真实 HTTP 实现。 */
export interface InboundTemplateApi {
  list: (page: number, pageSize: number) => Promise<{ rows: InboundTemplateRecord[]; total: number }>;
  create: (draft: InboundTemplateDraft) => Promise<unknown>;
  update: (id: string, rowVersion: number, draft: InboundTemplateDraft) => Promise<unknown>;
  publish: (id: string, rowVersion: number) => Promise<unknown>;
  products: (keyword: string) => Promise<{ id: string; label: string }[]>;
}

/** 配置维护入口。浏览器不生成质量门槛，发布使用服务端版本。 */
const props = defineProps<{
  api: InboundTemplateApi;
  errorText: (cause: unknown) => string;
}>();

const { t } = useI18n();
const title = computed(() => t("inboundTemplates.title"));
const profiles = computed<[InboundTemplateProfile, string][]>(() => [
  ["QUALITY_DEDUCTION", t("inboundTemplates.profileQualityDeduction")],
  ["SAMPLED_BULK", t("inboundTemplates.profileSampledBulk")],
  ["STEEL_LPN", t("inboundTemplates.profileSteelLpn")]
]);
const profileName = (profile: InboundTemplateProfile) => profiles.value.find(([key]) => key === profile)?.[1] ?? profile;
const rows = ref<InboundTemplateRecord[]>([]);
const limit = ref(20);
const page = ref(1);
const total = ref(0);
const busy = ref(false);
const error = ref("");
const issue = ref("");
const dialog = ref(false);
const editing = ref<InboundTemplateRecord>();
const form = ref<InboundTemplateDraft>();
const viewOnly = ref(false);
const metrics = ref<InboundTemplateMetric[]>([]);
const codesForFormula = computed(() => metrics.value.map(metric => metric.code.trim()).filter(Boolean));
const products = ref<{ id: string; label: string }[]>([]);
const productNames = ref<Record<string, string>>({});
let productRequest = 0;
const newMetric = (): InboundTemplateMetric => ({ code: "", unit: "", minimum: "", maximum: "", acceptMinimum: "", acceptMaximum: "" });
const newRule = (): InboundTemplateRule => ({ metric: "", baseline: "", multiplier: "" });
const metricFields = [
  ["code", "inboundTemplates.metricCode"], ["unit", "inboundTemplates.unit"], ["minimum", "inboundTemplates.validMinimum"],
  ["maximum", "inboundTemplates.validMaximum"], ["acceptMinimum", "inboundTemplates.passingMinimum"], ["acceptMaximum", "inboundTemplates.passingMaximum"]
] as const;
const columns = computed(() => [
  { key: "code", label: t("inboundTemplates.code") }, { key: "version", label: t("inboundTemplates.version") },
  { key: "profile", label: t("inboundTemplates.profile") }, { key: "status", label: t("inboundTemplates.status") },
  { key: "operations", label: t("inboundTemplates.actions"), width: 250 }
]);
const statusText = (status: string) => ({
  DRAFT: t("inboundTemplates.statusDraft"), PUBLISHED: t("inboundTemplates.statusPublished"), DISABLED: t("inboundTemplates.statusDisabled")
} as Record<string, string>)[status] ?? status;

async function load() {
  busy.value = true;
  error.value = "";
  try {
    const result = await props.api.list(page.value, limit.value);
    rows.value = result.rows;
    total.value = result.total;
  } catch (cause) {
    error.value = props.errorText(cause);
  } finally {
    busy.value = false;
  }
}

function changePage(next: number, size: number) {
  page.value = next;
  limit.value = size;
  void load();
}
onMounted(load);

/** 按名称搜索已授权商品，保留已选择项名称。 */
async function findProducts(keyword: string) {
  const generation = ++productRequest;
  try {
    const found = await props.api.products(keyword);
    if (generation !== productRequest) return;
    products.value = found;
    for (const item of found) productNames.value[item.id] = item.label;
  } catch (cause) {
    if (generation === productRequest) issue.value = props.errorText(cause);
  }
}

function open(row?: InboundTemplateRecord, readonly = false) {
  editing.value = row;
  viewOnly.value = readonly;
  issue.value = "";
  const initial: InboundTemplateDraft = { code: "", version: 1, profile: "SAMPLED_BULK", definition: { noticeProductIds: [] } };
  form.value = row ? (JSON.parse(JSON.stringify(row.draft)) as InboundTemplateDraft) : initial;
  const definition = form.value.definition;
  definition.noticeProductIds ??= [];
  if (definition.maxVarianceRatio != null) definition.maxVarianceRatio = String(definition.maxVarianceRatio);
  metrics.value = Object.entries(definition.qualityMetrics ?? {}).map(([code, rule]) => ({
    code, unit: rule.unit, minimum: String(rule.minimum), maximum: String(rule.maximum),
    acceptMinimum: String(rule.acceptMinimum), acceptMaximum: String(rule.acceptMaximum)
  }));
  if (!readonly && !metrics.value.length) metrics.value = [newMetric()];
  definition.deductionFormula ??= { version: "", moisture: newRule(), impurity: newRule() };
  dialog.value = true;
  void findProducts("");
}

/** 输入十进制文本以避免浏览器浮点舍入，最终范围校验由发布服务执行。 */
async function save() {
  const current = form.value;
  if (!current || viewOnly.value || busy.value) return;
  const source = current.definition;
  issue.value = "";
  const decimal = /^-?\d{1,18}(?:\.\d{1,12})?$/;
  const codes = metrics.value.map(row => row.code.trim());
  if (!current.code.trim() || !source.noticeProductIds.length || (current.profile !== "STEEL_LPN" &&
      (!metrics.value.length || new Set(codes).size !== codes.length || metrics.value.some(row =>
        !row.code.trim() || !row.unit.trim() || ![row.minimum, row.maximum, row.acceptMinimum, row.acceptMaximum].every(value => decimal.test(value)))))) {
    issue.value = t("inboundTemplates.incompleteTemplateError");
    return;
  }
  const definition: InboundTemplateDefinition = { noticeProductIds: source.noticeProductIds };
  if (current.profile === "STEEL_LPN") {
    if (!source.maxVarianceRatio || !decimal.test(source.maxVarianceRatio) || source.requireBothWeights == null) {
      issue.value = t("inboundTemplates.incompleteSteelError");
      return;
    }
    definition.maxVarianceRatio = source.maxVarianceRatio;
    definition.requireBothWeights = source.requireBothWeights;
  } else {
    definition.qualityMetrics = Object.fromEntries(metrics.value.map(({ code, ...rule }) => [code.trim(), rule]));
    if (current.profile === "QUALITY_DEDUCTION") definition.deductionFormula = source.deductionFormula;
  }
  const draft = { ...current, code: current.code.trim(), definition };
  busy.value = true;
  try {
    if (editing.value) await props.api.update(editing.value.id, editing.value.rowVersion, draft);
    else await props.api.create(draft);
    dialog.value = false;
    ElMessage.success(t("inboundTemplates.draftSaved"));
    await load();
  } catch (cause) {
    issue.value = props.errorText(cause);
  } finally {
    busy.value = false;
  }
}

async function publish(row: InboundTemplateRecord) {
  const confirmed = await ElMessageBox.confirm(
    t("inboundTemplates.publishConfirm"),
    t("inboundTemplates.publishTitle"),
    { type: "warning" }
  ).then(() => true, () => false);
  if (!confirmed || busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await props.api.publish(row.id, row.rowVersion);
    ElMessage.success(t("inboundTemplates.published"));
    await load();
  } catch (cause) {
    error.value = props.errorText(cause);
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <div class="management-page">
    <BusinessWorkspace :title="title">
      <template #data>
        <FloatingError :title="error" />
        <ManagementTable embedded :title="title" :rows="rows" :columns="columns" :loading="busy" :total="total" @refresh="load">
          <template #actions>
            <el-button v-operation="'BulkCommodityTemplate.save'" type="primary" @click="open()">{{ t("inboundTemplates.newDraft") }}</el-button>
          </template>
          <template #code="{row}">{{ row.draft.code }}</template>
          <template #version="{row}">{{ row.draft.version }}</template>
          <template #profile="{row}">{{ profileName(row.draft.profile) }}</template>
          <template #status="{row}">{{ statusText(row.status) }}</template>
          <template #operations="{row}">
            <el-button v-operation="'BulkCommodityTemplate.list'" link @click="open(row,true)">{{ t("inboundTemplates.view") }}</el-button>
            <el-button v-if="row.status==='DRAFT'" v-operation="'BulkCommodityTemplate.save'" link @click="open(row)">{{ t("inboundTemplates.edit") }}</el-button>
            <el-button v-if="row.status==='DRAFT'" v-operation="'BulkCommodityTemplate.publish'" link type="primary" @click="publish(row)">{{ t("inboundTemplates.publish") }}</el-button>
          </template>
          <template #pagination>
            <AppPagination :current-page="page" :page-size="limit" :total="total" :disabled="busy"
              layout="total, sizes, prev, pager, next" @update:current-page="next => changePage(next,limit)"
              @update:page-size="size => changePage(1,size)" />
          </template>
        </ManagementTable>
      </template>
    </BusinessWorkspace>
    <ManagedDialog v-model="dialog" :title="title" :busy="busy" width="min(820px, 95vw)">
      <FloatingError :title="issue" />
      <el-form v-if="form" label-position="top" :disabled="busy || viewOnly" @submit.prevent="save">
        <el-form-item :label="t('inboundTemplates.templateCode')" required><el-input v-model.trim="form.code" :readonly="!!editing" maxlength="64" /></el-form-item>
        <el-form-item :label="t('inboundTemplates.version')" required><el-input-number v-model="form.version" :min="1" :precision="0" :disabled="!!editing" /></el-form-item>
        <el-form-item :label="t('inboundTemplates.products')" required>
          <el-select v-model="form.definition.noticeProductIds" multiple filterable remote :remote-method="findProducts">
            <el-option v-for="item in [...products,...form.definition.noticeProductIds.filter(id=>!products.some(item=>item.id===id)).map(id=>({id,label:productNames[id]??id}))]"
              :key="item.id" :label="item.label" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('inboundTemplates.inboundProfile')" required>
          <el-select v-model="form.profile"><el-option v-for="[key,name] in profiles" :key="key" :label="name" :value="key" /></el-select>
        </el-form-item>
        <template v-if="form.profile==='STEEL_LPN'">
          <el-form-item :label="t('inboundTemplates.maxVarianceRatio')" required><el-input v-model.trim="form.definition.maxVarianceRatio" inputmode="decimal" /></el-form-item>
          <el-form-item :label="t('inboundTemplates.requireBothWeights')" required>
            <el-select v-model="form.definition.requireBothWeights">
              <el-option :label="t('inboundTemplates.yes')" :value="true" /><el-option :label="t('inboundTemplates.no')" :value="false" />
            </el-select>
          </el-form-item>
        </template>
        <template v-else>
          <el-card v-for="(metric,index) in metrics" :key="index" shadow="never">
            <el-form-item v-for="[key,labelKey] in metricFields" :key="key" :label="t(labelKey)" required>
              <el-input v-model.trim="metric[key]" />
            </el-form-item>
            <el-button v-operation="'BulkCommodityTemplate.save'" v-if="!viewOnly" link type="danger" @click="metrics.splice(index,1)">{{ t("inboundTemplates.removeMetric") }}</el-button>
          </el-card>
          <el-button v-operation="'BulkCommodityTemplate.save'" v-if="!viewOnly" plain @click="metrics.push(newMetric())">{{ t("inboundTemplates.addMetric") }}</el-button>
          <template v-if="form.profile==='QUALITY_DEDUCTION' && form.definition.deductionFormula">
            <el-form-item :label="t('inboundTemplates.formulaVersion')" required><el-input v-model.trim="form.definition.deductionFormula.version" /></el-form-item>
            <el-card v-for="key in (['moisture','impurity'] as const)" :key="key" shadow="never">
              <template #header>{{ t(key==='moisture' ? "inboundTemplates.moistureDeduction" : "inboundTemplates.impurityDeduction") }}</template>
              <el-form-item :label="t('inboundTemplates.metric')" required>
                <el-select v-model="form.definition.deductionFormula[key].metric">
                  <el-option v-for="value in codesForFormula" :key="value" :label="value" :value="value" />
                </el-select>
              </el-form-item>
              <el-form-item :label="t('inboundTemplates.baselinePercent')" required><el-input v-model.trim="form.definition.deductionFormula[key].baseline" inputmode="decimal" /></el-form-item>
              <el-form-item :label="t('inboundTemplates.multiplier')" required><el-input v-model.trim="form.definition.deductionFormula[key].multiplier" inputmode="decimal" /></el-form-item>
            </el-card>
          </template>
        </template>
      </el-form>
      <RecordAuditDetails v-if="editing?.audit" :audit="editing.audit" />
      <template #footer>
        <el-button v-operation="'BulkCommodityTemplate.list|BulkCommodityTemplate.save'" :disabled="busy" @click="dialog=false">{{ t("inboundTemplates.close") }}</el-button>
        <el-button v-if="!viewOnly" v-operation="'BulkCommodityTemplate.save'" type="primary" :loading="busy" @click="save">{{ t("inboundTemplates.saveDraft") }}</el-button>
      </template>
    </ManagedDialog>
  </div>
</template>
