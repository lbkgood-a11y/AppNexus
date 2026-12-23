<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import { FloatingError, ManagedDialog } from "@appnexus/ui";
import {
  PROJECT_ELEMENTS,
  PROJECT_MODES,
  toDraftInput,
  type ProjectDetail,
  type ProjectDraftInput,
  type ProjectKind,
  type ProjectOption,
  type ProjectOptionsApi,
  type ProjectOrganizationOption,
  type TradeProjectApi
} from "./index";

defineOptions({ inheritAttrs: false });

/** 业务项目主表新建/编辑弹窗：遵循用户单列窄弹窗要求，使用统一 el-form 字段校验与恒显边框标签。 */
const props = defineProps<{
  /** 是否显示弹窗。 */
  visible: boolean;
  /** 当前业务页面对应的项目形态。 */
  projectKind: ProjectKind;
  /** 待编辑项目详情；为空表示新建。 */
  detail?: ProjectDetail | null;
  /** 宿主注入的项目接口端口。 */
  api: TradeProjectApi;
  /** 宿主注入的主数据与字典选项端口。 */
  optionsApi: ProjectOptionsApi;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();

const emit = defineEmits<{
  (e: "update:visible", value: boolean): void;
  (e: "saved", id: string): void;
}>();

const { t } = useI18n();
const formRef = ref<FormInstance>();
const saving = ref(false);
const optionsLoading = ref(false);
const formError = ref("");
const optionsError = ref("");
const isEdit = computed(() => Boolean(props.detail?.header?.id));
const isChange = computed(() => props.detail?.header?.pendingAction === "CHANGE");

const organizations = ref<ProjectOrganizationOption[]>([]);
const staffOptions = ref<ProjectOption[]>([]);
const partnerOptions = ref<ProjectOption[]>([]);
const tradeTypeOptions = ref<{ value: string; name: string }[]>([]);
const parentOptions = ref<ProjectOption[]>([]);

const companyOptions = computed(() => organizations.value.filter(o => o.enabled && o.typeCode === "LEGAL_ENTITY"));
const departmentOptions = computed(() => {
  const nonLegal = organizations.value.filter(o => o.enabled && o.typeCode !== "LEGAL_ENTITY");
  return nonLegal.length ? nonLegal : organizations.value.filter(o => o.enabled);
});

const form = ref<ProjectDraftInput>(emptyDraft(props.projectKind));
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
}

async function loadOptions() {
  optionsLoading.value = true;
  optionsError.value = "";
  const results = await Promise.allSettled([
    props.optionsApi.organizations().then(rows => { organizations.value = rows; }),
    props.optionsApi.staff().then(rows => { staffOptions.value = rows; }),
    props.optionsApi.partners().then(rows => { partnerOptions.value = rows; }),
    props.optionsApi.tradeTypes().then(rows => { tradeTypeOptions.value = rows; }),
    props.api.references(new Date().toISOString().slice(0, 10)).then(refs => {
      parentOptions.value = refs.rows
        .filter(r => r.id !== props.detail?.header?.id)
        .map(r => ({ value: r.id, label: `${r.projectNo ?? ""} ${r.projectName ?? ""}`.trim() }));
    })
  ]);
  const failed = results.find(item => item.status === "rejected");
  if (failed) {
    optionsError.value = props.errorText(failed.reason);
  }
  optionsLoading.value = false;
}

watch(
  () => props.visible,
  open => {
    if (!open) return;
    formError.value = "";
    resetForm();
    void loadOptions();
  },
  { immediate: true }
);

async function save() {
  if (saving.value) return;
  formError.value = "";
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    const payload: ProjectDraftInput = {
      ...form.value,
      currency: form.value.currency?.trim().toUpperCase(),
      report1Currency: form.value.report1Currency?.trim().toUpperCase() || null,
      report2Currency: form.value.report2Currency?.trim().toUpperCase() || null,
      changeReason: isChange.value ? form.value.changeReason : undefined
    };
    if (isEdit.value && props.detail) {
      const id = props.detail.header.id;
      const version = Number(props.detail.header.version ?? 0);
      await props.api.update(id, version, payload);
      emit("saved", id);
    } else {
      const created = await props.api.create(payload);
      emit("saved", created.id);
    }
    emit("update:visible", false);
    ElMessage.success(t("tradeProject.messages.saved"));
  } catch (err) {
    formError.value = props.errorText(err);
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <ManagedDialog
    v-bind="$attrs"
    :model-value="visible"
    :title="isEdit ? t('tradeProject.actions.edit') : t('tradeProject.actions.create')"
    :busy="saving"
    :close-on-click-modal="false"
    top="4vh"
    width="min(560px, calc(100vw - 32px))"
    @update:model-value="val => emit('update:visible', val)"
    @closed="formRef?.clearValidate()"
  >
    <FloatingError :title="formError || optionsError" />
    <el-form
      ref="formRef"
      v-loading="optionsLoading"
      :model="form"
      :rules="rules"
      :disabled="saving"
      scroll-to-error
      class="business-border-label-form project-header-form"
      label-position="top"
      @submit.prevent="save"
    >
      <div v-if="isEdit" class="detail-readonly-field project-readonly-code">
        <span>{{ t("tradeProject.fields.projectNo") }}</span>
        <el-tooltip :content="form.projectNo" placement="top" :disabled="!form.projectNo">
          <strong class="project-readonly-code__value">{{ form.projectNo || "—" }}</strong>
        </el-tooltip>
      </div>
      <el-form-item v-else :label="t('tradeProject.fields.projectNo')" prop="projectNo">
        <el-input v-model="form.projectNo" maxlength="64" />
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.projectName')" prop="projectName">
        <el-input v-model="form.projectName" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.projectMode')" prop="projectMode">
        <el-select v-model="form.projectMode" clearable>
          <el-option v-for="m in PROJECT_MODES" :key="m" :value="m" :label="t('tradeProject.modes.' + m)" />
        </el-select>
      </el-form-item>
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
      <el-form-item :label="t('tradeProject.fields.tradeType')" prop="tradeType">
        <el-select v-model="form.tradeType" clearable filterable>
          <el-option v-for="o in tradeTypeOptions" :key="o.value" :value="o.value" :label="o.name" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.parentProjectId')" prop="parentProjectId">
        <el-select v-model="form.parentProjectId" clearable filterable>
          <el-option v-for="o in parentOptions" :key="o.value" :value="o.value" :label="o.label" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.projectDate')" prop="projectDate">
        <el-date-picker v-model="form.projectDate" type="date" value-format="YYYY-MM-DD" />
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
      <el-form-item :label="t('tradeProject.fields.effectiveDate')" prop="effectiveDate">
        <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.expiryDate')" prop="expiryDate">
        <el-date-picker v-model="form.expiryDate" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.currency')" prop="currency">
        <el-input v-model="form.currency" maxlength="3" />
      </el-form-item>
      <el-form-item :label="`${t('tradeProject.fields.localRate')} (${selectedCompanyCurrency || '—'})`" prop="localRate">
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
      <el-form-item :label="t('tradeProject.fields.businessElements')" data-form-style="special">
        <el-checkbox-group v-model="form.businessElements">
          <el-checkbox v-for="el in PROJECT_ELEMENTS" :key="el" :value="el">
            {{ t("tradeProject.elements." + el) }}
          </el-checkbox>
        </el-checkbox-group>
      </el-form-item>
      <el-form-item v-if="isChange" :label="t('tradeProject.fields.changeReason')" prop="changeReason">
        <el-input v-model="form.changeReason" type="textarea" :rows="2" maxlength="500" show-word-limit />
      </el-form-item>
      <el-form-item :label="t('tradeProject.fields.remark')" prop="remark">
        <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="1000" show-word-limit />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button v-if="!isEdit" v-operation="'TradeProject.create'" :disabled="saving" @click="emit('update:visible', false)">
        {{ t("tradeProject.actions.cancel") }}
      </el-button>
      <el-button v-else v-operation="'TradeProject.update'" :disabled="saving" @click="emit('update:visible', false)">
        {{ t("tradeProject.actions.cancel") }}
      </el-button>
      <el-button v-if="!isEdit" v-operation="'TradeProject.create'" type="primary" :loading="saving" @click="save">
        {{ t("tradeProject.actions.confirm") }}
      </el-button>
      <el-button v-else v-operation="'TradeProject.update'" type="primary" :loading="saving" @click="save">
        {{ t("tradeProject.actions.save") }}
      </el-button>
    </template>
  </ManagedDialog>
</template>

<style scoped>
.project-header-form :deep(.el-select),
.project-header-form :deep(.el-date-editor),
.project-header-form :deep(.el-input-number) {
  width: 100%;
  min-width: 0;
}

.project-readonly-code {
  margin-bottom: 10px;
}

.project-readonly-code__value {
  display: block;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
