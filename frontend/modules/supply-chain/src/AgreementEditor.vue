<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import CodingInput from "@appnexus/business-object/coding-input";
import AccountingGroupSelect from "@appnexus/master-data/accounting-group-select";
import type { AccountingGroupApi } from "@appnexus/master-data/accounting-group";
import { FloatingError, ManagedDialog, TabbedDetailTemplate, VxeColumn, VxeTable } from "@appnexus/ui";
import {
  AGREEMENT_CURRENCIES,
  type AgreementCodingApi,
  type AgreementDraftInput,
  type AgreementOption,
  type AgreementOptionsApi,
  type AgreementOrganizationOption,
  type AgreementTermInput,
  type AgreementType
} from "./index";

defineOptions({ inheritAttrs: false });

/** 协议新建与草稿编辑；金额一律由服务端计算后回显，页面不提交任何金额。 */
const props = defineProps<{
  type: AgreementType;
  /** 已保存的草稿标识；为空表示新建。 */
  id?: string;
  initial?: AgreementDraftInput;
  /** 编辑时加载的修订原快照本币，用于提示用户法人组织本币变化后的汇率确认。 */
  savedLocalCurrency?: string;
  /** 为 true 时编辑的是变更草稿，显示变更原因；新建草稿不得提交变更原因。 */
  changing?: boolean;
  saving: boolean;
  error: string;
  /** 宿主注入的主数据与业务字典选项读取端口。 */
  optionsApi: AgreementOptionsApi;
  /** 宿主注入的对象编码候选与发号端口。 */
  codingApi: AgreementCodingApi;
  /** 宿主注入的核算组查询与部门默认核算组端口。 */
  accountingGroupApi: AccountingGroupApi;
  /** 宿主注入的安全错误文案提取函数。 */
  errorText: (cause: unknown) => string;
}>();
const emit = defineEmits<{ save: [draft: AgreementDraftInput] }>();
/** 页头保存与表单回车共用提交；系统信息由详情页提供真实审计记录。 */
defineSlots<{ header: (props: { submit: () => void; termOpen: boolean }) => unknown; system?: () => unknown }>();

const operation = computed(() => (props.id ? "SupplyAgreement.update" : "SupplyAgreement.create"));
const activeTab = ref("lines");
const { t } = useI18n();

const draft = ref<AgreementDraftInput>(emptyDraft(props.type));
const optionsError = ref("");
const organizations = ref<AgreementOrganizationOption[]>([]);
const staff = ref<AgreementOption[]>([]);
const partners = ref<AgreementOption[]>([]);
const products = ref<AgreementOption[]>([]);
const units = ref<AgreementOption[]>([]);
const dictionaries = ref<Record<string, AgreementOption[]>>({});
const reportCurrencies = ref<{ report1?: string; report2?: string }>({});
const localError = ref("");
const termOpen = ref(false);
const termDraft = ref<AgreementTermInput>({ termLevel: 1, termNo: "", title: "", content: "" });
const termIndex = ref(-1);

const hasPurchase = computed(() => props.type !== "SALES");
const hasSales = computed(() => props.type !== "PURCHASE");
const legalEntities = computed(() => organizations.value.filter(row => row.typeCode === "LEGAL_ENTITY" && row.enabled));
const departments = computed(() => organizations.value.filter(row => row.typeCode !== "LEGAL_ENTITY" && row.enabled));
const selectedCompany = computed(() => legalEntities.value.find(row => row.value === draft.value.companyId));
/** 法人组织本币由服务端读取，页面只据此判断同币种是否固定为 1。 */
const localCurrency = computed(() => selectedCompany.value?.localCurrency ?? "");
const localCurrencyWarning = ref("");

function emptyDraft(type: AgreementType): AgreementDraftInput {
  return {
    agreementNo: "", agreementType: type, counterAgreementNo: "", agreementNature: "", tradeType: "",
    signingType: "", companyId: "", departmentId: "", staffId: "", accountingGroupId: "",
    counterpartyId: "", supplierId: "",
    customerId: "", signingDate: null, signingPlace: "", bidNo: "", effectiveDate: null, expiryDate: null,
    currency: "", localRate: null, report1Rate: null, report2Rate: null, commissionCurrency: "",
    commissionBasis: "", commissionRate: null, commissionPartyId: "", remark: "",
    lines: [], settlements: [], terms: []
  };
}

function dictionary(key: string): AgreementOption[] {
  return dictionaries.value[key] ?? [];
}

/** 各引用目录按自身的读取权限加载，单个来源失败时保留其余可用选项。 */
async function loadOptions() {
  optionsError.value = "";
  const api = props.optionsApi;
  const entries = [
    ["agreementNature", api.agreementNatures], ["tradeType", api.tradeTypes],
    ["signingType", api.signingTypes], ["timing", api.settlementTimings],
    ["paymentMethod", api.paymentMethods], ["dueDateBasis", api.dueDateBases],
    ["commissionBasis", api.commissionBases]
  ] as const;
  const results = await Promise.allSettled([
    api.organizations().then(rows => { organizations.value = rows; }),
    api.staff().then(rows => { staff.value = rows; }),
    api.partners().then(rows => { partners.value = rows; }),
    api.products().then(rows => { products.value = rows; }),
    api.units().then(rows => { units.value = rows; }),
    api.reportCurrencies().then(report => { reportCurrencies.value = report; }),
    ...entries.map(([key, load]) => load().then(rows => {
      dictionaries.value[key] = rows.map(row => ({ value: row.value, label: row.name }));
    }))
  ]);
  const failure = results.find(result => result.status === "rejected");
  if (failure) {
    optionsError.value = props.errorText(failure.reason) || t("supplyAgreement.messages.optionsLoadFailed");
  }
}

watch(() => [props.type, props.id, props.initial] as const, ([type, , initial]) => {
  draft.value = initial ? structuredClone(initial) : emptyDraft(type);
  localError.value = "";
  localCurrencyWarning.value = "";
  void loadOptions();
}, { immediate: true });

watch(localCurrency, (current, previous) => {
  if (!current) {
    localCurrencyWarning.value = "";
    return;
  }
  const changedFromSaved = Boolean(props.savedLocalCurrency) && current !== props.savedLocalCurrency;
  const changedInForm = Boolean(previous) && current !== previous;
  if (changedFromSaved || changedInForm) {
    if (!sameCurrency(current)) {
      draft.value.localRate = null;
      localCurrencyWarning.value = t("supplyAgreement.messages.localCurrencyChanged", { currency: current });
    } else {
      localCurrencyWarning.value = "";
    }
  }
});

/** 切换业务部门时清空已选核算组并尝试带出部门默认核算组；无权限或未配置时保持留空。 */
async function handleDepartmentChange(departmentId?: string) {
  draft.value.accountingGroupId = "";
  if (!departmentId) return;
  try {
    const res = await props.accountingGroupApi.defaultForDepartment(departmentId);
    if (res.found && res.option && draft.value.departmentId === departmentId) {
      draft.value.accountingGroupId = res.option.id;
    }
  } catch {
    // 部门无默认核算组或缺少权限时保持留空由用户选填或服务端兜底。
  }
}

/** 同币种汇率由服务端固定为 1；页面同步显示，避免用户误填。 */
function sameCurrency(target?: string) {
  return Boolean(target) && draft.value.currency === target;
}

function addLine() {
  draft.value.lines.push({
    productId: "", unitId: "", quantity: undefined,
    purchaseUnitPrice: undefined, purchaseTaxRate: hasPurchase.value ? 0 : undefined,
    salesUnitPrice: undefined, salesTaxRate: hasSales.value ? 0 : undefined, remark: ""
  });
}

function removeLine(index: number) {
  draft.value.lines.splice(index, 1);
}

function addSettlement(side: string) {
  draft.value.settlements.push({
    side, timing: "", paymentMethod: "", dueDateBasis: "", termDays: null,
    expectedDate: null, ratio: undefined, remark: ""
  });
}

function removeSettlement(index: number) {
  draft.value.settlements.splice(index, 1);
}

function openTerm(index: number) {
  termIndex.value = index;
  termDraft.value = index < 0
    ? { termLevel: 1, termNo: "", title: "", content: "" }
    : { ...draft.value.terms[index] };
  termOpen.value = true;
}

function saveTerm() {
  if (!termDraft.value.title?.trim() || !termDraft.value.content?.trim()) {
    localError.value = t("supplyAgreement.validation.termRequired");
    return;
  }
  // VxeTable 在数据集引用变化时刷新普通列和固定列，避免表格继续显示旧条款。
  const terms = [...draft.value.terms];
  if (termIndex.value < 0) terms.push({ ...termDraft.value });
  else terms[termIndex.value] = { ...termDraft.value };
  draft.value.terms = terms;
  termOpen.value = false;
  localError.value = "";
}

function removeTerm(index: number) {
  draft.value.terms = draft.value.terms.filter((_, rowIndex) => rowIndex !== index);
}

function numberOrNull(value: unknown) {
  if (value === "" || value === null || value === undefined) return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function optionalText(value?: string | null) {
  const trimmed = value?.trim();
  return trimmed ? trimmed : undefined;
}

function submit() {
  if (props.saving || termOpen.value) return;
  localError.value = "";
  if (!draft.value.agreementNo?.trim()) {
    localError.value = t("supplyAgreement.validation.agreementNoRequired");
    return;
  }
  if (!draft.value.companyId || !draft.value.departmentId || !draft.value.staffId) {
    localError.value = t("supplyAgreement.validation.ownershipRequired");
    return;
  }
  if (!draft.value.counterpartyId) {
    localError.value = t("supplyAgreement.validation.counterpartyRequired");
    return;
  }
  if (hasPurchase.value && !draft.value.supplierId) {
    localError.value = t("supplyAgreement.validation.supplierRequired");
    return;
  }
  if (hasSales.value && !draft.value.customerId) {
    localError.value = t("supplyAgreement.validation.customerRequired");
    return;
  }
  if (!draft.value.currency) {
    localError.value = t("supplyAgreement.validation.currencyRequired");
    return;
  }
  for (let index = 0; index < draft.value.lines.length; index++) {
    const line = draft.value.lines[index];
    const rowNo = index + 1;
    if (!line.productId || !line.unitId) {
      localError.value = t("supplyAgreement.validation.lineProductUnitRequired", { row: rowNo });
      activeTab.value = "lines";
      return;
    }
    const qty = numberOrNull(line.quantity);
    if (qty === null || qty <= 0) {
      localError.value = t("supplyAgreement.validation.lineQuantityPositive", { row: rowNo });
      activeTab.value = "lines";
      return;
    }
    if (hasPurchase.value) {
      const price = numberOrNull(line.purchaseUnitPrice);
      const rate = numberOrNull(line.purchaseTaxRate) ?? 0;
      if (price === null || price < 0) {
        localError.value = t("supplyAgreement.validation.linePurchasePriceInvalid", { row: rowNo });
        activeTab.value = "lines";
        return;
      }
      if (rate < 0 || rate >= 1) {
        localError.value = t("supplyAgreement.validation.linePurchaseTaxRateInvalid", { row: rowNo });
        activeTab.value = "lines";
        return;
      }
    }
    if (hasSales.value) {
      const price = numberOrNull(line.salesUnitPrice);
      const rate = numberOrNull(line.salesTaxRate) ?? 0;
      if (price === null || price < 0) {
        localError.value = t("supplyAgreement.validation.lineSalesPriceInvalid", { row: rowNo });
        activeTab.value = "lines";
        return;
      }
      if (rate < 0 || rate >= 1) {
        localError.value = t("supplyAgreement.validation.lineSalesTaxRateInvalid", { row: rowNo });
        activeTab.value = "lines";
        return;
      }
    }
  }
  const payload: AgreementDraftInput = {
    agreementNo: draft.value.agreementNo.trim(),
    agreementType: draft.value.agreementType,
    counterAgreementNo: optionalText(draft.value.counterAgreementNo),
    agreementNature: optionalText(draft.value.agreementNature),
    tradeType: optionalText(draft.value.tradeType),
    signingType: optionalText(draft.value.signingType),
    companyId: draft.value.companyId,
    departmentId: draft.value.departmentId,
    staffId: draft.value.staffId,
    accountingGroupId: optionalText(draft.value.accountingGroupId),
    counterpartyId: draft.value.counterpartyId,
    supplierId: optionalText(draft.value.supplierId),
    customerId: optionalText(draft.value.customerId),
    signingDate: draft.value.signingDate || null,
    signingPlace: optionalText(draft.value.signingPlace),
    bidNo: optionalText(draft.value.bidNo),
    effectiveDate: draft.value.effectiveDate || null,
    expiryDate: draft.value.expiryDate || null,
    currency: draft.value.currency,
    localRate: sameCurrency(localCurrency.value) ? 1 : numberOrNull(draft.value.localRate),
    report1Rate: sameCurrency(reportCurrencies.value.report1) ? 1 : numberOrNull(draft.value.report1Rate),
    report2Rate: sameCurrency(reportCurrencies.value.report2) ? 1 : numberOrNull(draft.value.report2Rate),
    commissionCurrency: optionalText(draft.value.commissionCurrency),
    commissionBasis: optionalText(draft.value.commissionBasis),
    commissionRate: numberOrNull(draft.value.commissionRate),
    commissionPartyId: optionalText(draft.value.commissionPartyId),
    remark: optionalText(draft.value.remark),
    lines: draft.value.lines.map(line => ({
      lineKey: optionalText(line.lineKey), productId: optionalText(line.productId), unitId: optionalText(line.unitId),
      quantity: numberOrNull(line.quantity) ?? undefined,
      customerId: props.type === "TRIPARTITE" ? optionalText(line.customerId) : undefined,
      purchaseUnitPrice: hasPurchase.value ? (numberOrNull(line.purchaseUnitPrice) ?? undefined) : undefined,
      purchaseTaxRate: hasPurchase.value ? (numberOrNull(line.purchaseTaxRate) ?? 0) : undefined,
      salesUnitPrice: hasSales.value ? (numberOrNull(line.salesUnitPrice) ?? undefined) : undefined,
      salesTaxRate: hasSales.value ? (numberOrNull(line.salesTaxRate) ?? 0) : undefined,
      remark: optionalText(line.remark)
    })),
    settlements: draft.value.settlements.map(settlement => ({
      side: optionalText(settlement.side),
      timing: optionalText(settlement.timing),
      paymentMethod: optionalText(settlement.paymentMethod),
      dueDateBasis: optionalText(settlement.dueDateBasis),
      termDays: settlement.termDays ?? null,
      expectedDate: settlement.expectedDate || null,
      ratio: numberOrNull(settlement.ratio) ?? undefined,
      remark: optionalText(settlement.remark)
    })),
    terms: draft.value.terms.map(term => ({ ...term })),
    // 服务端拒绝在非变更草稿上提交变更原因，新建与首次草稿保存时省略该字段。
    changeReason: props.changing ? optionalText(draft.value.changeReason) : undefined
  };
  emit("save", payload);
}
</script>

<template>
  <TabbedDetailTemplate v-bind="$attrs" master-data system-last>
    <template #header><slot name="header" :submit="submit" :term-open="termOpen" /></template>
    <template #content>
      <FloatingError :title="error || optionsError || localError" />
      <el-form class="detail-profile-form detail-border-label-form" label-position="top" :disabled="saving" @submit.prevent="submit">
        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("supplyAgreement.sections.agreementInfo") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('supplyAgreement.fields.agreementNo')" required>
              <CodingInput
                v-if="!id"
                :model-value="draft.agreementNo ?? ''"
                operation="SupplyAgreement.create"
                :max-length="64"
                :options="codingApi.listOptions"
                :issue="codingApi.issue"
                :error-text="errorText"
                @update:model-value="value => { draft.agreementNo = value; }"
              />
              <span v-else>{{ draft.agreementNo }}</span>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.counterAgreementNo')">
              <el-input v-model="draft.counterAgreementNo" maxlength="64" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.agreementNature')">
              <el-select v-model="draft.agreementNature" clearable>
                <el-option v-for="row in dictionary('agreementNature')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.tradeType')">
              <el-select v-model="draft.tradeType" clearable>
                <el-option v-for="row in dictionary('tradeType')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.signingType')">
              <el-select v-model="draft.signingType" clearable>
                <el-option v-for="row in dictionary('signingType')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.signingDate')">
              <el-date-picker v-model="draft.signingDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.signingPlace')">
              <el-input v-model="draft.signingPlace" maxlength="200" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.bidNo')">
              <el-input v-model="draft.bidNo" maxlength="64" />
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("supplyAgreement.sections.ownershipAndParties") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('supplyAgreement.fields.companyId')" required>
              <el-select v-model="draft.companyId" filterable clearable>
                <el-option v-for="row in legalEntities" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.departmentId')" required>
              <el-select v-model="draft.departmentId" filterable clearable @change="handleDepartmentChange">
                <el-option v-for="row in departments" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.staffId')" required>
              <el-select v-model="draft.staffId" filterable clearable>
                <el-option v-for="row in staff" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.accountingGroupId')">
              <AccountingGroupSelect
                v-model="draft.accountingGroupId"
                :department-id="draft.departmentId"
                :api="accountingGroupApi"
                :placeholder="t('supplyAgreement.placeholders.accountingGroup')"
              />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.counterpartyName')" required>
              <el-select v-model="draft.counterpartyId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="hasPurchase" :label="t('supplyAgreement.fields.supplierName')" required>
              <el-select v-model="draft.supplierId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="hasSales" :label="t('supplyAgreement.fields.customerName')" required>
              <el-select v-model="draft.customerId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("supplyAgreement.sections.validityAndCurrency") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('supplyAgreement.fields.effectiveDate')">
              <el-date-picker v-model="draft.effectiveDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.expiryDate')">
              <el-date-picker v-model="draft.expiryDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.currency')" required>
              <el-select v-model="draft.currency" filterable clearable>
                <el-option v-for="value in AGREEMENT_CURRENCIES" :key="value" :label="value" :value="value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.localCurrency')">
              <span>{{ localCurrency || "—" }}</span>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.localRate')">
              <el-input-number v-if="!sameCurrency(localCurrency)" v-model="draft.localRate" :min="0" :precision="6" :step="0.000001" :controls="false" />
              <span v-else>1</span>
              <div v-if="localCurrencyWarning" class="el-form-item__error">{{ localCurrencyWarning }}</div>
            </el-form-item>
            <template v-if="reportCurrencies.report1">
              <el-form-item :label="t('supplyAgreement.fields.report1Currency')">
                <span>{{ reportCurrencies.report1 }}</span>
              </el-form-item>
              <el-form-item :label="t('supplyAgreement.fields.report1Rate')">
                <el-input-number v-if="!sameCurrency(reportCurrencies.report1)" v-model="draft.report1Rate" :min="0" :precision="6" :step="0.000001" :controls="false" />
                <span v-else>1</span>
              </el-form-item>
            </template>
            <template v-if="reportCurrencies.report2">
              <el-form-item :label="t('supplyAgreement.fields.report2Currency')">
                <span>{{ reportCurrencies.report2 }}</span>
              </el-form-item>
              <el-form-item :label="t('supplyAgreement.fields.report2Rate')">
                <el-input-number v-if="!sameCurrency(reportCurrencies.report2)" v-model="draft.report2Rate" :min="0" :precision="6" :step="0.000001" :controls="false" />
                <span v-else>1</span>
              </el-form-item>
            </template>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header>
            <div class="detail-section-heading"><h2>{{ t("supplyAgreement.sections.commissionAndNotes") }}</h2></div>
          </template>
          <div class="detail-field-grid">
            <el-form-item :label="t('supplyAgreement.fields.commissionCurrency')">
              <el-select v-model="draft.commissionCurrency" filterable clearable>
                <el-option v-for="value in AGREEMENT_CURRENCIES" :key="value" :label="value" :value="value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.commissionBasis')">
              <el-select v-model="draft.commissionBasis" clearable>
                <el-option v-for="row in dictionary('commissionBasis')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.commissionRate')">
              <el-input-number v-model="draft.commissionRate" :min="0" :max="1" :precision="4" :step="0.0001" :controls="false" />
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.commissionPartyName')">
              <el-select v-model="draft.commissionPartyId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('supplyAgreement.fields.remark')" class="detail-field-wide">
              <el-input v-model="draft.remark" type="textarea" :rows="2" maxlength="1000" show-word-limit />
            </el-form-item>
            <el-form-item v-if="changing" :label="t('supplyAgreement.fields.changeReason')" class="detail-field-wide">
              <el-input
                v-model="draft.changeReason"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                :placeholder="t('supplyAgreement.placeholders.changeReason')"
              />
            </el-form-item>
          </div>
        </el-card>
      </el-form>
    </template>
    <template #tabs>
      <el-tabs v-model="activeTab" :inert="saving">
        <el-tab-pane :label="t('supplyAgreement.tabs.lines')" name="lines" lazy>
          <VxeTable class="agreement-editor-subtable" :data="draft.lines" border="inner" size="small" :column-config="{ resizable: true }" max-height="420">
            <VxeColumn type="seq" :title="t('supplyAgreement.fields.seq')" width="70" />
            <VxeColumn field="productId" :title="t('supplyAgreement.fields.productName') + ' *'" min-width="180">
              <template #default="{ row }">
                <el-select v-model="row.productId" filterable clearable>
                  <el-option v-for="option in products" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="unitId" :title="t('supplyAgreement.fields.unitName') + ' *'" min-width="140">
              <template #default="{ row }">
                <el-select v-model="row.unitId" filterable clearable>
                  <el-option v-for="option in units" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="quantity" :title="t('supplyAgreement.fields.quantity') + ' *'" min-width="135">
              <template #default="{ row }">
                <el-input-number v-model="row.quantity" :min="0" :precision="6" :step="0.000001" :controls="false" />
              </template>
            </VxeColumn>
            <VxeColumn v-if="type === 'TRIPARTITE'" field="customerId" :title="t('supplyAgreement.fields.lineCustomer')" min-width="180">
              <template #default="{ row }">
                <el-select
                  v-model="row.customerId"
                  filterable
                  clearable
                  :placeholder="t('supplyAgreement.placeholders.inheritHeaderCustomer')"
                >
                  <el-option v-for="option in partners" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn v-if="hasPurchase" field="purchaseUnitPrice" :title="t('supplyAgreement.fields.purchaseUnitPrice') + ' *'" min-width="155">
              <template #default="{ row }">
                <el-input-number v-model="row.purchaseUnitPrice" :min="0" :precision="6" :step="0.000001" :controls="false" />
              </template>
            </VxeColumn>
            <VxeColumn v-if="hasPurchase" field="purchaseTaxRate" :title="t('supplyAgreement.fields.purchaseTaxRateRequired')" min-width="145">
              <template #default="{ row }">
                <el-input-number v-model="row.purchaseTaxRate" :min="0" :max="0.9999" :precision="4" :step="0.0001" :controls="false" placeholder="0.13" />
              </template>
            </VxeColumn>
            <VxeColumn v-if="hasSales" field="salesUnitPrice" :title="t('supplyAgreement.fields.salesUnitPrice') + ' *'" min-width="155">
              <template #default="{ row }">
                <el-input-number v-model="row.salesUnitPrice" :min="0" :precision="6" :step="0.000001" :controls="false" />
              </template>
            </VxeColumn>
            <VxeColumn v-if="hasSales" field="salesTaxRate" :title="t('supplyAgreement.fields.salesTaxRateRequired')" min-width="145">
              <template #default="{ row }">
                <el-input-number v-model="row.salesTaxRate" :min="0" :max="0.9999" :precision="4" :step="0.0001" :controls="false" placeholder="0.13" />
              </template>
            </VxeColumn>
            <VxeColumn field="remark" :title="t('supplyAgreement.fields.remark')" min-width="160">
              <template #default="{ row }"><el-input v-model="row.remark" maxlength="500" /></template>
            </VxeColumn>
            <VxeColumn :title="t('supplyAgreement.fields.operations')" width="90" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="danger" @click="removeLine(rowIndex)">
                  {{ t("supplyAgreement.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-operation="operation" @click="addLine">{{ t("supplyAgreement.actions.addLine") }}</el-button>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.settlements')" name="settlements" lazy>
          <VxeTable class="agreement-editor-subtable" :data="draft.settlements" border="inner" size="small" :column-config="{ resizable: true }" max-height="320">
            <VxeColumn field="side" :title="t('supplyAgreement.fields.side')" min-width="120">
              <template #default="{ row }">
                <el-select v-model="row.side">
                  <el-option v-if="hasPurchase" value="PURCHASE" :label="t('supplyAgreement.states.PURCHASE')" />
                  <el-option v-if="hasSales" value="SALES" :label="t('supplyAgreement.states.SALES')" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="timing" :title="t('supplyAgreement.fields.timing')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.timing">
                  <el-option v-for="option in dictionary('timing')" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="paymentMethod" :title="t('supplyAgreement.fields.paymentMethod')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.paymentMethod">
                  <el-option v-for="option in dictionary('paymentMethod')" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="dueDateBasis" :title="t('supplyAgreement.fields.dueDateBasis')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.dueDateBasis">
                  <el-option v-for="option in dictionary('dueDateBasis')" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="termDays" :title="t('supplyAgreement.fields.termDays')" min-width="130">
              <template #default="{ row }">
                <el-input-number v-model="row.termDays" :min="0" :precision="0" :controls="false" />
              </template>
            </VxeColumn>
            <VxeColumn field="expectedDate" :title="t('supplyAgreement.fields.expectedDate')" min-width="170">
              <template #default="{ row }">
                <el-date-picker v-model="row.expectedDate" type="date" value-format="YYYY-MM-DD" />
              </template>
            </VxeColumn>
            <VxeColumn field="ratio" :title="t('supplyAgreement.fields.ratio')" min-width="130">
              <template #default="{ row }">
                <el-input-number v-model="row.ratio" :min="0" :max="1" :precision="4" :step="0.0001" :controls="false" />
              </template>
            </VxeColumn>
            <VxeColumn field="remark" :title="t('supplyAgreement.fields.remark')" min-width="160">
              <template #default="{ row }"><el-input v-model="row.remark" maxlength="500" /></template>
            </VxeColumn>
            <VxeColumn :title="t('supplyAgreement.fields.operations')" width="90" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="danger" @click="removeSettlement(rowIndex)">
                  {{ t("supplyAgreement.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-if="hasPurchase" v-operation="operation" @click="addSettlement('PURCHASE')">
              {{ t("supplyAgreement.actions.addPurchaseSettlement") }}
            </el-button>
            <el-button v-if="hasSales" v-operation="operation" @click="addSettlement('SALES')">
              {{ t("supplyAgreement.actions.addSalesSettlement") }}
            </el-button>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="t('supplyAgreement.tabs.terms')" name="terms" lazy>
          <VxeTable :data="draft.terms" border="inner" size="small" :column-config="{ resizable: true }" max-height="320">
            <VxeColumn type="seq" :title="t('supplyAgreement.fields.seq')" width="70" />
            <VxeColumn field="termLevel" :title="t('supplyAgreement.fields.termLevel')" width="90" />
            <VxeColumn field="termNo" :title="t('supplyAgreement.fields.termNo')" min-width="130" />
            <VxeColumn field="title" :title="t('supplyAgreement.fields.title')" min-width="180" />
            <VxeColumn field="content" :title="t('supplyAgreement.fields.content')" min-width="320" />
            <VxeColumn :title="t('supplyAgreement.fields.operations')" width="150" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="primary" @click="openTerm(rowIndex)">
                  {{ t("supplyAgreement.actions.edit") }}
                </el-button>
                <el-button v-operation="operation" link type="danger" @click="removeTerm(rowIndex)">
                  {{ t("supplyAgreement.actions.remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-operation="operation" @click="openTerm(-1)">{{ t("supplyAgreement.actions.addTerm") }}</el-button>
          </div>
        </el-tab-pane>
      </el-tabs>
      <ManagedDialog
        v-model="termOpen"
        :title="t('supplyAgreement.dialogs.termTitle')"
        :busy="saving"
        :close-on-click-modal="false"
      >
        <el-form class="business-border-label-form" label-position="top">
          <el-form-item :label="t('supplyAgreement.fields.termLevel')" required>
            <el-input-number v-model="termDraft.termLevel" :min="1" :max="5" :precision="0" />
          </el-form-item>
          <el-form-item :label="t('supplyAgreement.fields.termNo')">
            <el-input v-model="termDraft.termNo" maxlength="32" />
          </el-form-item>
          <el-form-item :label="t('supplyAgreement.fields.title')" required>
            <el-input v-model="termDraft.title" maxlength="200" />
          </el-form-item>
          <el-form-item :label="t('supplyAgreement.fields.content')" required>
            <el-input v-model="termDraft.content" type="textarea" :rows="6" maxlength="20000" show-word-limit />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="operation" @click="termOpen = false">{{ t("supplyAgreement.actions.cancel") }}</el-button>
          <el-button v-operation="operation" type="primary" @click="saveTerm">{{ t("supplyAgreement.actions.confirm") }}</el-button>
        </template>
      </ManagedDialog>
    </template>
    <template v-if="$slots.system" #system><slot name="system" /></template>
  </TabbedDetailTemplate>
</template>

<style scoped>
.agreement-editor-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-top: 8px;
}
.agreement-editor-subtable :deep(.el-select),
.agreement-editor-subtable :deep(.el-input-number),
.agreement-editor-subtable :deep(.el-date-editor) {
  width: 100%;
}
</style>
