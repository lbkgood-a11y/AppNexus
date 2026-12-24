<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import CodingInput from "@appnexus/business-object/coding-input";
import { FloatingError, TabbedDetailTemplate, VxeColumn, VxeTable, setErrorFeedback } from "@appnexus/ui";
import ProjectLineDialog from "./ProjectLineDialog.vue";
import {
  PROJECT_ELEMENTS,
  PROJECT_MODES,
  previewLineAmounts,
  projectStatusKey,
  projectStatusTone,
  toDraftInput,
  type ProjectCodingApi,
  type ProjectDetail,
  type ProjectDraftInput,
  type ProjectKind,
  type ProjectLineInput,
  type ProjectOption,
  type ProjectOptionsApi,
  type ProjectOrganizationOption,
  type TradeProjectApi
} from "./index";

defineOptions({ inheritAttrs: false });

/** 业务项目新建与草稿编辑页：复用 TabbedDetailTemplate master-data 多列样板，主表与采销明细同页编辑并原子保存。 */
const props = defineProps<{
  /** 当前业务页面对应的项目形态。 */
  projectKind: ProjectKind;
  /** 待编辑项目详情；为空表示新建。 */
  detail?: ProjectDetail | null;
  /** 宿主注入的项目接口端口。 */
  api: TradeProjectApi;
  /** 宿主注入的主数据与字典选项端口。 */
  optionsApi: ProjectOptionsApi;
  /** 宿主注入的对象编码规则与发号端口。 */
  codingApi?: ProjectCodingApi;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();

const emit = defineEmits<{
  saved: [id: string];
}>();

defineSlots<{
  header: (props: { submit: () => void; lineDialogOpen: boolean; saving: boolean }) => unknown;
  system?: () => unknown;
}>();

const { t } = useI18n();
const formRef = ref<FormInstance>();
const saving = ref(false);
const optionsLoading = ref(false);
const formError = ref("");
const optionsError = ref("");
const activeTab = ref("purLines");

const isEdit = computed(() => Boolean(props.detail?.header?.id));
const isChange = computed(() => props.detail?.header?.pendingAction === "CHANGE");
const operation = computed(() => (isEdit.value ? "TradeProject.update" : "TradeProject.create"));
const statusKey = computed(() => projectStatusKey(props.detail?.header));
const statusTone = computed(() => projectStatusTone(statusKey.value));

const organizations = ref<ProjectOrganizationOption[]>([]);
const staffOptions = ref<ProjectOption[]>([]);
const partnerOptions = ref<ProjectOption[]>([]);
const productOptions = ref<ProjectOption[]>([]);
const unitOptions = ref<ProjectOption[]>([]);
const tradeTypeOptions = ref<{ value: string; name: string }[]>([]);
const parentOptions = ref<ProjectOption[]>([]);

const companyOptions = computed(() => organizations.value.filter(o => o.enabled && o.typeCode === "LEGAL_ENTITY"));
const departmentOptions = computed(() => {
  const nonLegal = organizations.value.filter(o => o.enabled && o.typeCode !== "LEGAL_ENTITY");
  return nonLegal.length ? nonLegal : organizations.value.filter(o => o.enabled);
});

const productLabels = computed(() => new Map(productOptions.value.map(o => [o.value, o.label])));
const unitLabels = computed(() => new Map(unitOptions.value.map(o => [o.value, o.label])));

const form = ref<ProjectDraftInput>(emptyDraft(props.projectKind));
const baseline = ref("");
const dirty = computed(() => JSON.stringify(form.value) !== baseline.value);
let pendingAttempt: { body: string; key: string } | undefined;

const lineDialogOpen = ref(false);
const lineSide = ref<"pur" | "sale">("pur");
const lineIndex = ref(-1);
const lineInitial = ref<ProjectLineInput | null>(null);

const selectedCompanyCurrency = computed(
  () => companyOptions.value.find(o => o.value === form.value.companyId)?.localCurrency ?? ""
);

const currencyPattern = /^[A-Z]{3}$/;

const rules = computed<FormRules>(() => ({
  projectNo: isEdit.value
    ? []
    : [{ required: true, whitespace: true, message: t("tradeProject.validation.projectNoRequired"), trigger: "blur" }],
  projectName: [
    { required: true, whitespace: true, message: t("tradeProject.validation.projectNameRequired"), trigger: "blur" }
  ],
  companyId: [{ required: true, message: t("tradeProject.validation.companyRequired"), trigger: "change" }],
  departmentId: [{ required: true, message: t("tradeProject.validation.departmentRequired"), trigger: "change" }],
  staffId: [{ required: true, message: t("tradeProject.validation.staffRequired"), trigger: "change" }],
  currency: [{ pattern: currencyPattern, message: t("tradeProject.validation.currencyRule"), trigger: "blur" }],
  report1Currency: [
    {
      validator: (_rule, value: string | null | undefined, callback) => {
        if (!value || currencyPattern.test(value)) callback();
        else callback(new Error(t("tradeProject.validation.currencyRule")));
      },
      trigger: "blur"
    }
  ],
  report2Currency: [
    {
      validator: (_rule, value: string | null | undefined, callback) => {
        if (!value || currencyPattern.test(value)) callback();
        else callback(new Error(t("tradeProject.validation.currencyRule")));
      },
      trigger: "blur"
    }
  ],
  localRate: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value == null || value > 0) callback();
        else callback(new Error(t("tradeProject.validation.rateRule")));
      },
      trigger: "change"
    }
  ],
  report1Rate: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value == null || value > 0) callback();
        else callback(new Error(t("tradeProject.validation.rateRule")));
      },
      trigger: "change"
    }
  ],
  report2Rate: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value == null || value > 0) callback();
        else callback(new Error(t("tradeProject.validation.rateRule")));
      },
      trigger: "change"
    }
  ],
  expiryDate: [
    {
      validator: (_rule, value: string | null | undefined, callback) => {
        if (value && form.value.effectiveDate && value < form.value.effectiveDate) {
          callback(new Error(t("tradeProject.validation.expiryBeforeEffective")));
        } else {
          callback();
        }
      },
      trigger: "change"
    }
  ],
  changeReason: isChange.value
    ? [{ required: true, whitespace: true, message: t("tradeProject.validation.changeReasonRequired"), trigger: "blur" }]
    : []
}));

function emptyDraft(kind: ProjectKind): ProjectDraftInput {
  return {
    projectNo: "",
    projectKind: kind,
    parentProjectId: null,
    projectName: "",
    projectDate: null,
    projectMode: kind === "SALE_FOR_BUY" ? "SALE_FOR_BUY" : "BUY_FOR_SALE",
    busiType: "",
    tradeType: "",
    businessElements:
      kind === "SALE_FOR_BUY"
        ? ["DOMESTIC_SALE", "DOMESTIC_PURCHASE"]
        : ["DOMESTIC_PURCHASE", "DOMESTIC_SALE"],
    companyId: undefined,
    departmentId: undefined,
    staffId: undefined,
    accountingGroupId: null,
    customerId: null,
    supplierId: null,
    trusterId: null,
    effectiveDate: null,
    expiryDate: null,
    currency: "CNY",
    localRate: 1,
    report1Currency: null,
    report1Rate: null,
    report2Currency: null,
    report2Rate: null,
    remark: "",
    changeReason: "",
    purLines: [],
    saleLines: []
  };
}

function resetForm() {
  if (props.detail && (props.detail.working || props.detail.current)) {
    form.value = toDraftInput(props.detail, props.projectKind);
  } else {
    form.value = emptyDraft(props.projectKind);
  }
  baseline.value = JSON.stringify(form.value);
  pendingAttempt = undefined;
  activeTab.value = "purLines";
  formRef.value?.clearValidate();
}

async function loadOptions() {
  optionsLoading.value = true;
  optionsError.value = "";
  const results = await Promise.allSettled([
    props.optionsApi.organizations().then(rows => { organizations.value = rows; }),
    props.optionsApi.staff().then(rows => { staffOptions.value = rows; }),
    props.optionsApi.partners().then(rows => { partnerOptions.value = rows; }),
    props.optionsApi.products().then(rows => { productOptions.value = rows; }),
    props.optionsApi.units().then(rows => { unitOptions.value = rows; }),
    props.optionsApi.tradeTypes().then(rows => { tradeTypeOptions.value = rows; }),
    props.api.references(new Date().toISOString().slice(0, 10)).then(refs => {
      parentOptions.value = refs.rows
        .filter(r => r.id !== props.detail?.header?.id)
        .map(r => ({ value: r.id, label: `${r.projectNo ?? ""} ${r.projectName ?? ""}`.trim() }));
    })
  ]);
  const failed = results.find(item => item.status === "rejected");
  if (failed) {
    await setErrorFeedback(optionsError, props.errorText(failed.reason));
  }
  optionsLoading.value = false;
}

watch(
  () => [props.projectKind, props.detail] as const,
  () => {
    formError.value = "";
    resetForm();
    void loadOptions();
  },
  { immediate: true }
);

function openAddLine(side: "pur" | "sale") {
  lineSide.value = side;
  lineIndex.value = -1;
  lineInitial.value = null;
  lineDialogOpen.value = true;
}

function openEditLine(side: "pur" | "sale", row: ProjectLineInput, index: number) {
  lineSide.value = side;
  lineIndex.value = index;
  lineInitial.value = { ...row };
  lineDialogOpen.value = true;
}

function applyLine(line: ProjectLineInput) {
  if (lineSide.value === "pur") {
    const next = [...form.value.purLines];
    if (lineIndex.value >= 0) next[lineIndex.value] = line;
    else next.push(line);
    form.value.purLines = next;
  } else {
    const next = [...form.value.saleLines];
    if (lineIndex.value >= 0) next[lineIndex.value] = line;
    else next.push(line);
    form.value.saleLines = next;
  }
  lineDialogOpen.value = false;
}

function removeLine(side: "pur" | "sale", index: number) {
  if (side === "pur") {
    form.value.purLines = form.value.purLines.filter((_, i) => i !== index);
  } else {
    form.value.saleLines = form.value.saleLines.filter((_, i) => i !== index);
  }
}

function copyPurToSaleLocal() {
  if (!form.value.purLines.length) return;
  const existingKeys = new Set(form.value.saleLines.map(line => line.linkedPurLineKey).filter(Boolean));
  const copied = form.value.purLines
    .filter(line => !line.lineKey || !existingKeys.has(line.lineKey))
    .map<ProjectLineInput>(line => ({
      ...line,
      lineKey: undefined,
      linkedSaleLineKey: undefined,
      linkedPurLineKey: line.lineKey ?? null,
      detailCategory: line.detailCategory === "PUR120" ? "SALE120" : "SALE110"
    }));
  if (copied.length) {
    form.value.saleLines = [...form.value.saleLines, ...copied];
  }
  ElMessage.success(t("tradeProject.messages.copiedLocal"));
}

async function save() {
  if (saving.value || lineDialogOpen.value) return;
  formError.value = "";
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  const payload: ProjectDraftInput = {
    ...form.value,
    projectNo: form.value.projectNo?.trim(),
    projectName: form.value.projectName?.trim(),
    currency: form.value.currency?.trim().toUpperCase(),
    report1Currency: form.value.report1Currency?.trim().toUpperCase() || null,
    report2Currency: form.value.report2Currency?.trim().toUpperCase() || null,
    changeReason: isChange.value ? form.value.changeReason : undefined
  };
  const body = JSON.stringify(payload);
  if (pendingAttempt?.body !== body) pendingAttempt = { body, key: crypto.randomUUID() };
  saving.value = true;
  try {
    let savedId: string;
    if (isEdit.value && props.detail) {
      savedId = props.detail.header.id;
      const version = Number(props.detail.header.version ?? 0);
      await props.api.update(savedId, version, payload, pendingAttempt.key);
    } else {
      const created = await props.api.create(payload, pendingAttempt.key);
      savedId = created.id;
    }
    pendingAttempt = undefined;
    baseline.value = JSON.stringify(form.value);
    ElMessage.success(t("tradeProject.messages.saved"));
    emit("saved", savedId);
  } catch (err) {
    await setErrorFeedback(formError, props.errorText(err));
  } finally {
    saving.value = false;
  }
}

defineExpose({ dirty, submit: save });
</script>

<template>
  <TabbedDetailTemplate v-bind="$attrs" master-data system-last>
    <template #header>
      <slot name="header" :submit="save" :line-dialog-open="lineDialogOpen" :saving="saving" />
    </template>

    <template #content>
      <FloatingError :title="formError || optionsError" />
      <el-form
        ref="formRef"
        v-loading="optionsLoading"
        :model="form"
        :rules="rules"
        :disabled="saving"
        scroll-to-error
        class="detail-profile-form detail-border-label-form project-editor-form"
        label-position="top"
        @submit.prevent="save"
      >
        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("tradeProject.sections.basic") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('tradeProject.fields.projectNo')" prop="projectNo" :required="!isEdit">
              <template v-if="!isEdit">
                <CodingInput
                  v-if="codingApi"
                  :model-value="form.projectNo ?? ''"
                  operation="TradeProject.create"
                  :max-length="64"
                  :disabled="saving"
                  :options="codingApi.listOptions"
                  :issue="codingApi.issue"
                  :error-text="errorText"
                  @update:model-value="value => { form.projectNo = value; }"
                />
                <el-input v-else v-model="form.projectNo" maxlength="64" />
              </template>
              <el-tooltip v-else :content="form.projectNo" placement="top" :disabled="!form.projectNo">
                <span class="detail-code-value" tabindex="0">{{ form.projectNo || "—" }}</span>
              </el-tooltip>
            </el-form-item>

            <el-form-item v-if="isEdit" :label="t('tradeProject.fields.status')">
              <div class="detail-status-value">
                <el-tag class="app-status-tag" :type="statusTone">
                  {{ t("tradeProject.states." + statusKey) }}
                </el-tag>
              </div>
            </el-form-item>

            <el-form-item :label="t('tradeProject.fields.projectName')" prop="projectName">
              <el-input v-model="form.projectName" maxlength="200" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.projectMode')" prop="projectMode">
              <el-select v-model="form.projectMode" clearable>
                <el-option v-for="m in PROJECT_MODES" :key="m" :value="m" :label="t('tradeProject.modes.' + m)" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.tradeType')" prop="tradeType">
              <el-select v-model="form.tradeType" clearable filterable>
                <el-option v-for="o in tradeTypeOptions" :key="o.value" :value="o.value" :label="o.name" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.projectDate')" prop="projectDate">
              <el-date-picker v-model="form.projectDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.parentProjectId')" prop="parentProjectId">
              <el-select v-model="form.parentProjectId" clearable filterable>
                <el-option v-for="o in parentOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.effectiveDate')" prop="effectiveDate">
              <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.expiryDate')" prop="expiryDate">
              <el-date-picker v-model="form.expiryDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("tradeProject.sections.ownershipAndParties") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('tradeProject.fields.companyId')" prop="companyId">
              <el-select v-model="form.companyId" filterable>
                <el-option v-for="o in companyOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.departmentId')" prop="departmentId">
              <el-select v-model="form.departmentId" filterable>
                <el-option v-for="o in departmentOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.staffId')" prop="staffId">
              <el-select v-model="form.staffId" filterable>
                <el-option v-for="o in staffOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.customerId')" prop="customerId">
              <el-select v-model="form.customerId" clearable filterable>
                <el-option v-for="o in partnerOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.supplierId')" prop="supplierId">
              <el-select v-model="form.supplierId" clearable filterable>
                <el-option v-for="o in partnerOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.trusterId')" prop="trusterId">
              <el-select v-model="form.trusterId" clearable filterable>
                <el-option v-for="o in partnerOptions" :key="o.value" :value="o.value" :label="o.label" />
              </el-select>
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("tradeProject.sections.currencyAndElements") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('tradeProject.fields.currency')" prop="currency">
              <el-input v-model="form.currency" maxlength="3" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.localCurrency')">
              <div class="detail-status-value">{{ selectedCompanyCurrency || "—" }}</div>
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.localRate')" prop="localRate">
              <el-input-number v-model="form.localRate" :precision="6" :min="0" :controls="false" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.report1Currency')" prop="report1Currency">
              <el-input v-model="form.report1Currency" maxlength="3" placeholder="USD" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.report1Rate')" prop="report1Rate">
              <el-input-number v-model="form.report1Rate" :precision="6" :min="0" :controls="false" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.report2Currency')" prop="report2Currency">
              <el-input v-model="form.report2Currency" maxlength="3" placeholder="EUR" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.report2Rate')" prop="report2Rate">
              <el-input-number v-model="form.report2Rate" :precision="6" :min="0" :controls="false" />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.businessElements')" class="detail-field-wide">
              <div class="project-elements-box">
                <el-checkbox-group v-model="form.businessElements">
                  <el-checkbox v-for="el in PROJECT_ELEMENTS" :key="el" :value="el">
                    {{ t("tradeProject.elements." + el) }}
                  </el-checkbox>
                </el-checkbox-group>
              </div>
            </el-form-item>
            <el-form-item v-if="isChange" :label="t('tradeProject.fields.changeReason')" prop="changeReason" class="detail-field-wide">
              <el-input v-model="form.changeReason" type="textarea" :rows="2" maxlength="500" show-word-limit />
            </el-form-item>
            <el-form-item :label="t('tradeProject.fields.remark')" prop="remark" class="detail-field-wide">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="1000" show-word-limit />
            </el-form-item>
          </div>
        </el-card>
      </el-form>
    </template>

    <template #tabs>
      <el-tabs v-model="activeTab" :inert="saving">
        <el-tab-pane name="purLines" :label="`${t('tradeProject.tabs.purLines')} (${form.purLines.length})`">
          <div class="project-editor-toolbar">
            <el-button v-operation="operation" type="primary" size="small" :disabled="saving" @click="openAddLine('pur')">
              {{ t("tradeProject.actions.addPurLine") }}
            </el-button>
          </div>
          <VxeTable :data="form.purLines" :column-config="{ resizable: true }" border="inner" size="small">
            <VxeColumn field="detailCategory" :title="t('tradeProject.fields.detailCategory')" width="96">
              <template #default="{ row }">{{ t("tradeProject.categories." + row.detailCategory) }}</template>
            </VxeColumn>
            <VxeColumn field="productId" :title="t('tradeProject.fields.productId')" min-width="140">
              <template #default="{ row }">{{ (row.productId && productLabels.get(row.productId)) || "—" }}</template>
            </VxeColumn>
            <VxeColumn field="contractQty" :title="t('tradeProject.fields.contractQty')" width="96" align="right" />
            <VxeColumn field="contractUnitId" :title="t('tradeProject.fields.contractUnitId')" width="84">
              <template #default="{ row }">{{ (row.contractUnitId && unitLabels.get(row.contractUnitId)) || "—" }}</template>
            </VxeColumn>
            <VxeColumn field="taxPrice" :title="t('tradeProject.fields.taxPrice')" width="96" align="right" />
            <VxeColumn field="vatRate" :title="t('tradeProject.fields.vatRate')" width="84" align="right" />
            <VxeColumn :title="t('tradeProject.fields.taxAmt')" width="104" align="right">
              <template #default="{ row }">{{ previewLineAmounts(row).taxAmt }}</template>
            </VxeColumn>
            <VxeColumn field="expectDeliveryDate" :title="t('tradeProject.fields.expectDeliveryDate')" width="112" />
            <VxeColumn field="batchNo" :title="t('tradeProject.fields.batchNo')" width="100" />
            <VxeColumn :title="t('tradeProject.actions.operations')" width="140" fixed="right">
              <template #default="{ row, rowIndex }">
                <el-button v-operation="operation" link type="primary" :disabled="saving" @click="openEditLine('pur', row, rowIndex)">
                  {{ t("tradeProject.actions.edit") }}
                </el-button>
                <el-button v-operation="operation" link type="danger" :disabled="saving" @click="removeLine('pur', rowIndex)">
                  {{ t("tradeProject.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
        </el-tab-pane>

        <el-tab-pane name="saleLines" :label="`${t('tradeProject.tabs.saleLines')} (${form.saleLines.length})`">
          <div class="project-editor-toolbar">
            <el-button
              v-if="form.purLines.length"
              v-operation="operation"
              size="small"
              :disabled="saving"
              @click="copyPurToSaleLocal"
            >
              {{ t("tradeProject.actions.copyPurToSale") }}
            </el-button>
            <el-button v-operation="operation" type="primary" size="small" :disabled="saving" @click="openAddLine('sale')">
              {{ t("tradeProject.actions.addSaleLine") }}
            </el-button>
          </div>
          <VxeTable :data="form.saleLines" :column-config="{ resizable: true }" border="inner" size="small">
            <VxeColumn field="detailCategory" :title="t('tradeProject.fields.detailCategory')" width="96">
              <template #default="{ row }">{{ t("tradeProject.categories." + row.detailCategory) }}</template>
            </VxeColumn>
            <VxeColumn field="productId" :title="t('tradeProject.fields.productId')" min-width="140">
              <template #default="{ row }">{{ (row.productId && productLabels.get(row.productId)) || "—" }}</template>
            </VxeColumn>
            <VxeColumn field="contractQty" :title="t('tradeProject.fields.contractQty')" width="96" align="right" />
            <VxeColumn field="contractUnitId" :title="t('tradeProject.fields.contractUnitId')" width="84">
              <template #default="{ row }">{{ (row.contractUnitId && unitLabels.get(row.contractUnitId)) || "—" }}</template>
            </VxeColumn>
            <VxeColumn field="taxPrice" :title="t('tradeProject.fields.taxPrice')" width="96" align="right" />
            <VxeColumn field="vatRate" :title="t('tradeProject.fields.vatRate')" width="84" align="right" />
            <VxeColumn :title="t('tradeProject.fields.taxAmt')" width="104" align="right">
              <template #default="{ row }">{{ previewLineAmounts(row).taxAmt }}</template>
            </VxeColumn>
            <VxeColumn field="expectDeliveryDate" :title="t('tradeProject.fields.expectDeliveryDate')" width="112" />
            <VxeColumn field="batchNo" :title="t('tradeProject.fields.batchNo')" width="100" />
            <VxeColumn :title="t('tradeProject.actions.operations')" width="140" fixed="right">
              <template #default="{ row, rowIndex }">
                <el-button v-operation="operation" link type="primary" :disabled="saving" @click="openEditLine('sale', row, rowIndex)">
                  {{ t("tradeProject.actions.edit") }}
                </el-button>
                <el-button v-operation="operation" link type="danger" :disabled="saving" @click="removeLine('sale', rowIndex)">
                  {{ t("tradeProject.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
        </el-tab-pane>
      </el-tabs>

      <ProjectLineDialog
        v-if="lineDialogOpen"
        v-model:visible="lineDialogOpen"
        :side="lineSide"
        :initial="lineInitial"
        :options-api="optionsApi"
        :busy="saving"
        :error-text="errorText"
        @submit="applyLine"
      />
    </template>

    <template v-if="$slots.system" #system>
      <slot name="system" />
    </template>
  </TabbedDetailTemplate>
</template>

<style scoped>
.project-editor-form :deep(.el-select),
.project-editor-form :deep(.el-date-editor),
.project-editor-form :deep(.el-input-number) {
  width: 100%;
  min-width: 0;
}

.project-elements-box {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  width: 100%;
  min-height: 36px;
  padding: 6px 11px;
  box-sizing: border-box;
  border-radius: var(--el-border-radius-base);
  box-shadow: 0 0 0 1px var(--el-border-color) inset;
}

.project-elements-box :deep(.el-checkbox-group) {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
}

.detail-code-value:focus-visible {
  outline: var(--el-border-width) solid var(--el-color-primary);
  outline-offset: 1px;
}

.project-editor-toolbar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-bottom: 8px;
}

.project-editor-toolbar :deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
