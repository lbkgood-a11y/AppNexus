<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { FormInstance, FormRules } from "element-plus";
import { FloatingError, ManagedDialog, setErrorFeedback } from "@appnexus/ui";
import {
  PUR_CATEGORIES,
  SALE_CATEGORIES,
  previewLineAmounts,
  type ProjectLineInput,
  type ProjectOption,
  type ProjectOptionsApi
} from "./index";

defineOptions({ inheritAttrs: false });

/** 业务项目采购/销售规划明细编辑弹窗：按 Q9/Q10 契约采集单行字段，金额以服务端保存重算为准。 */
const props = defineProps<{
  /** 是否显示弹窗。 */
  visible: boolean;
  /** 明细方向：pur 为采购规划明细，sale 为销售规划明细。 */
  side: "pur" | "sale";
  /** 编辑中的明细快照；为空表示新增。 */
  initial?: ProjectLineInput | null;
  /** 宿主注入的主数据选项端口（商品与计量单位）。 */
  optionsApi: ProjectOptionsApi;
  /** 保存提交中状态。 */
  busy?: boolean;
  /** 宿主回传的保存错误文案。 */
  error?: string;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();

const emit = defineEmits<{
  (e: "update:visible", value: boolean): void;
  (e: "submit", line: ProjectLineInput): void;
}>();

const { t } = useI18n();
const formRef = ref<FormInstance>();
const optionsLoading = ref(false);
const optionsError = ref("");
const products = ref<ProjectOption[]>([]);
const units = ref<ProjectOption[]>([]);

const isPur = computed(() => props.side === "pur");
const isEdit = computed(() => Boolean(props.initial?.lineKey || props.initial?.productId));
const categories = computed(() => (isPur.value ? PUR_CATEGORIES : SALE_CATEGORIES));
const dialogTitle = computed(() => {
  if (isPur.value) return t(isEdit.value ? "tradeProject.actions.editPurLine" : "tradeProject.actions.addPurLine");
  return t(isEdit.value ? "tradeProject.actions.editSaleLine" : "tradeProject.actions.addSaleLine");
});

const form = ref<ProjectLineInput>(emptyLine());
const preview = computed(() => previewLineAmounts(form.value));

function emptyLine(): ProjectLineInput {
  return {
    detailCategory: isPur.value ? "PUR110" : "SALE110",
    productId: undefined,
    hsCode: "",
    isSample: false,
    expectDeliveryDate: null,
    contractQty: 1,
    contractUnitId: undefined,
    standardUnitId: undefined,
    conversionRate: 1,
    taxPrice: 0,
    vatRate: 0,
    brightCmsRate: null,
    darkCmsRate: null,
    fobAmt: null,
    cifAmt: null,
    batchNo: "",
    produceDate: null,
    invalidDate: null,
    remark: ""
  };
}

const rateValidator = (_rule: unknown, value: number | null | undefined, callback: (err?: Error) => void) => {
  if (value == null || (value >= 0 && value <= 1)) callback();
  else callback(new Error(t("tradeProject.validation.rateRange")));
};

const rules = computed<FormRules>(() => ({
  detailCategory: [{ required: true, message: t("tradeProject.validation.categoryRequired"), trigger: "change" }],
  productId: [{ required: true, message: t("tradeProject.validation.productRequired"), trigger: "change" }],
  contractUnitId: [{ required: true, message: t("tradeProject.validation.unitRequired"), trigger: "change" }],
  contractQty: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value != null && value > 0) callback();
        else callback(new Error(t("tradeProject.validation.qtyPositive")));
      },
      trigger: "change"
    }
  ],
  conversionRate: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value == null || value > 0) callback();
        else callback(new Error(t("tradeProject.validation.convPositive")));
      },
      trigger: "change"
    }
  ],
  taxPrice: [
    {
      validator: (_rule, value: number | null | undefined, callback) => {
        if (value != null && value >= 0) callback();
        else callback(new Error(t("tradeProject.validation.priceNonNegative")));
      },
      trigger: "change"
    }
  ],
  vatRate: [{ validator: rateValidator, trigger: "change" }],
  brightCmsRate: [{ validator: rateValidator, trigger: "change" }],
  darkCmsRate: [{ validator: rateValidator, trigger: "change" }],
  invalidDate: [
    {
      validator: (_rule, value: string | null | undefined, callback) => {
        if (value && form.value.produceDate && value < form.value.produceDate) {
          callback(new Error(t("tradeProject.validation.invalidBeforeProduce")));
        } else {
          callback();
        }
      },
      trigger: "change"
    }
  ]
}));

async function loadOptions() {
  optionsLoading.value = true;
  optionsError.value = "";
  const results = await Promise.allSettled([
    props.optionsApi.products().then(rows => { products.value = rows; }),
    props.optionsApi.units().then(rows => { units.value = rows; })
  ]);
  const failed = results.find(item => item.status === "rejected");
  if (failed) {
    await setErrorFeedback(optionsError, props.errorText(failed.reason));
  }
  optionsLoading.value = false;
}

watch(
  () => props.visible,
  open => {
    if (!open) return;
    // props.initial 为 Vue 响应式代理，使用浅拷贝避免 structuredClone 抛出 DataCloneError。
    form.value = props.initial ? { ...props.initial } : emptyLine();
    void loadOptions();
  },
  { immediate: true }
);

async function submit() {
  if (props.busy) return;
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  emit("submit", {
    ...form.value,
    standardUnitId: form.value.standardUnitId || form.value.contractUnitId,
    conversionRate: form.value.conversionRate ?? 1,
    vatRate: form.value.vatRate ?? 0,
    hsCode: form.value.hsCode?.trim() ?? "",
    batchNo: form.value.batchNo?.trim() ?? "",
    remark: form.value.remark?.trim() ?? ""
  });
}
</script>

<template>
  <ManagedDialog
    v-bind="$attrs"
    :model-value="visible"
    :title="dialogTitle"
    :busy="busy"
    :close-on-click-modal="false"
    top="4vh"
    width="min(680px, calc(100vw - 32px))"
    @update:model-value="val => emit('update:visible', val)"
    @closed="formRef?.clearValidate()"
  >
    <FloatingError :title="error || optionsError" />
    <el-form
      ref="formRef"
      v-loading="optionsLoading"
      :model="form"
      :rules="rules"
      :disabled="busy"
      scroll-to-error
      class="business-border-label-form project-line-form"
      label-position="top"
      @submit.prevent="submit"
    >
      <div class="line-form-grid">
        <el-form-item :label="t('tradeProject.fields.detailCategory')" prop="detailCategory">
          <el-select v-model="form.detailCategory">
            <el-option v-for="c in categories" :key="c" :value="c" :label="t('tradeProject.categories.' + c)" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.productId')" prop="productId">
          <el-select v-model="form.productId" filterable>
            <el-option v-for="o in products" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.contractUnitId')" prop="contractUnitId">
          <el-select v-model="form.contractUnitId" filterable>
            <el-option v-for="o in units" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.standardUnitId')" prop="standardUnitId">
          <el-select v-model="form.standardUnitId" clearable filterable>
            <el-option v-for="o in units" :key="o.value" :value="o.value" :label="o.label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.contractQty')" prop="contractQty">
          <el-input-number v-model="form.contractQty" :precision="6" :min="0" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.conversionRate')" prop="conversionRate">
          <el-input-number v-model="form.conversionRate" :precision="6" :min="0" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.taxPrice')" prop="taxPrice">
          <el-input-number v-model="form.taxPrice" :precision="6" :min="0" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.vatRate')" prop="vatRate">
          <el-input-number v-model="form.vatRate" :precision="6" :step="0.01" :min="0" :max="1" :controls="false" placeholder="0.13" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.expectDeliveryDate')" prop="expectDeliveryDate">
          <el-date-picker v-model="form.expectDeliveryDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.hsCode')" prop="hsCode">
          <el-input v-model="form.hsCode" maxlength="32" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.brightCmsRate')" prop="brightCmsRate">
          <el-input-number v-model="form.brightCmsRate" :precision="6" :step="0.01" :min="0" :max="1" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.darkCmsRate')" prop="darkCmsRate">
          <el-input-number v-model="form.darkCmsRate" :precision="6" :step="0.01" :min="0" :max="1" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.fobAmt')" prop="fobAmt">
          <el-input-number v-model="form.fobAmt" :precision="2" :min="0" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.cifAmt')" prop="cifAmt">
          <el-input-number v-model="form.cifAmt" :precision="2" :min="0" :controls="false" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.batchNo')" prop="batchNo">
          <el-input v-model="form.batchNo" maxlength="64" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.produceDate')" prop="produceDate">
          <el-date-picker v-model="form.produceDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.invalidDate')" prop="invalidDate">
          <el-date-picker v-model="form.invalidDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.isSample')" data-form-style="special">
          <el-switch v-model="form.isSample" :active-text="t('tradeProject.messages.yes')" :inactive-text="t('tradeProject.messages.no')" />
        </el-form-item>
        <el-form-item :label="t('tradeProject.fields.remark')" prop="remark" class="line-form-span">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
      </div>
    </el-form>

    <template #footer>
      <div class="line-footer">
        <div class="line-preview">
          <span>{{ t("tradeProject.fields.standardQty") }}: <strong>{{ preview.standardQty }}</strong></span>
          <span>{{ t("tradeProject.fields.taxAmt") }}: <strong>{{ preview.taxAmt }}</strong></span>
          <span>{{ t("tradeProject.fields.vatAmt") }}: <strong>{{ preview.vatAmt }}</strong></span>
          <small>{{ t("tradeProject.messages.previewHint") }}</small>
        </div>
        <div class="line-footer-actions">
          <el-button v-operation="'TradeProject.update'" :disabled="busy" @click="emit('update:visible', false)">
            {{ t("tradeProject.actions.cancel") }}
          </el-button>
          <el-button v-operation="'TradeProject.update'" type="primary" :loading="busy" @click="submit">
            {{ t("tradeProject.actions.confirm") }}
          </el-button>
        </div>
      </div>
    </template>
  </ManagedDialog>
</template>

<style scoped>
.line-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.line-form-span {
  grid-column: 1 / -1;
}

.project-line-form :deep(.el-select),
.project-line-form :deep(.el-date-editor),
.project-line-form :deep(.el-input-number) {
  width: 100%;
  min-width: 0;
}

.line-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 16px;
}

.line-footer-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.line-footer-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.line-preview {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 12px;
  color: var(--el-text-color-regular);
  font-size: 12px;
  text-align: left;
}

.line-preview strong {
  color: var(--el-text-color-primary);
}

.line-preview small {
  color: var(--el-text-color-secondary);
}

@media (max-width: 600px) {
  .line-form-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
