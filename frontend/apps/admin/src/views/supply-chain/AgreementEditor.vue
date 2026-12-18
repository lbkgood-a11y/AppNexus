<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage } from "element-plus";
import CodingInput from "@appnexus/business-object/coding-input";
import { FloatingError, ManagedDialog, TabbedDetailTemplate, VxeColumn, VxeTable } from "@appnexus/ui";
import { issueObjectCode, listCodingOptions } from "@/api/objectExecution";
import { accountingGroupApi } from "@/api/masterData";
import AccountingGroupSelect from "@appnexus/master-data/accounting-group-select";
import { requestErrorMessage } from "@/utils/http";
import type { AgreementDraftInput, AgreementLineInput, AgreementSettlementInput, AgreementTermInput,
  AgreementType } from "@/api/supplyAgreements";
import { agreementOptions, currencies, type Option, type OrganizationOption } from "./agreementOptions";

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
}>();
const emit = defineEmits<{ save: [draft: AgreementDraftInput] }>();
/** 页头保存与表单回车共用提交；系统信息由详情页提供真实审计记录。 */
defineSlots<{ header: (props: { submit: () => void; termOpen: boolean }) => unknown; system?: () => unknown }>();
const operation = computed(() => props.id ? "SupplyAgreement.update" : "SupplyAgreement.create");
const activeTab = ref("lines");
const { locale } = useI18n();
const text = (zh: string, en: string) => locale.value.startsWith("zh") ? zh : en;

const draft = ref<AgreementDraftInput>(emptyDraft(props.type));
const optionsError = ref("");
const organizations = ref<OrganizationOption[]>([]);
const staff = ref<Option[]>([]);
const partners = ref<Option[]>([]);
const products = ref<Option[]>([]);
const units = ref<Option[]>([]);
const dictionaries = ref<Record<string, Option[]>>({});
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

function dictionary(key: string): Option[] {
  return dictionaries.value[key] ?? [];
}

/** 各引用目录按自身的读取权限加载，单个来源失败时保留其余可用选项。 */
async function loadOptions() {
  optionsError.value = "";
  const entries = [
    ["agreementNature", agreementOptions.agreementNatures], ["tradeType", agreementOptions.tradeTypes],
    ["signingType", agreementOptions.signingTypes], ["timing", agreementOptions.settlementTimings],
    ["paymentMethod", agreementOptions.paymentMethods], ["dueDateBasis", agreementOptions.dueDateBases],
    ["commissionBasis", agreementOptions.commissionBases]
  ] as const;
  const results = await Promise.allSettled([
    agreementOptions.organizations().then(rows => { organizations.value = rows; }),
    agreementOptions.staff().then(rows => { staff.value = rows; }),
    agreementOptions.partners().then(rows => { partners.value = rows; }),
    agreementOptions.products().then(rows => { products.value = rows; }),
    agreementOptions.units().then(rows => { units.value = rows; }),
    agreementOptions.reportCurrencies().then(report => { reportCurrencies.value = report; }),
    ...entries.map(([key, load]) => load().then(rows => {
      dictionaries.value[key] = rows.map(row => ({ value: row.value, label: row.name }));
    }))
  ]);
  const failure = results.find(result => result.status === "rejected");
  if (failure) optionsError.value = requestErrorMessage(failure.reason) || text("选项加载失败", "Unable to load options");
}

watch(() => [props.type, props.id, props.initial] as const, ([type, id, initial]) => {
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
      localCurrencyWarning.value = text(
        `法人组织本币已变更为 ${current}，请重新确认本币汇率后再保存提交`,
        `Legal entity currency changed to ${current}; please confirm local exchange rate before saving/submitting.`
      );
    } else {
      localCurrencyWarning.value = "";
    }
  }
});

async function handleDepartmentChange(departmentId?: string) {
  draft.value.accountingGroupId = "";
  if (!departmentId) return;
  try {
    const res = await accountingGroupApi.defaultForDepartment(departmentId);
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
  draft.value.lines.push({ productId: "", unitId: "", quantity: undefined,
    purchaseUnitPrice: undefined, purchaseTaxRate: hasPurchase.value ? 0 : undefined,
    salesUnitPrice: undefined, salesTaxRate: hasSales.value ? 0 : undefined, remark: "" });
}
function removeLine(index: number) {
  draft.value.lines.splice(index, 1);
}
function addSettlement(side: string) {
  draft.value.settlements.push({ side, timing: "", paymentMethod: "", dueDateBasis: "", termDays: null,
    expectedDate: null, ratio: undefined, remark: "" });
}
function removeSettlement(index: number) {
  draft.value.settlements.splice(index, 1);
}
function openTerm(index: number) {
  termIndex.value = index;
  termDraft.value = index < 0 ? { termLevel: 1, termNo: "", title: "", content: "" }
    : { ...draft.value.terms[index] };
  termOpen.value = true;
}
function saveTerm() {
  if (!termDraft.value.title?.trim() || !termDraft.value.content?.trim()) {
    localError.value = text("条款标题和正文必填", "Term title and content are required");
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
    localError.value = text("请填写协议编号", "Enter the agreement number");
    return;
  }
  if (!draft.value.companyId || !draft.value.departmentId || !draft.value.staffId) {
    localError.value = text("请选择法人组织、业务部门和业务员", "Select the legal entity, department and staff member");
    return;
  }
  if (!draft.value.counterpartyId) {
    localError.value = text("请选择协议方", "Select the counterparty");
    return;
  }
  if (hasPurchase.value && !draft.value.supplierId) {
    localError.value = text("请选择供应商", "Select the supplier");
    return;
  }
  if (hasSales.value && !draft.value.customerId) {
    localError.value = text("请选择客户", "Select the customer");
    return;
  }
  if (!draft.value.currency) {
    localError.value = text("请选择协议原币", "Select the agreement currency");
    return;
  }
  for (let index = 0; index < draft.value.lines.length; index++) {
    const line = draft.value.lines[index];
    const rowNo = index + 1;
    if (!line.productId || !line.unitId) {
      localError.value = text(`第 ${rowNo} 行明细请选择商品与计量单位`, `Select product and unit on line ${rowNo}`);
      activeTab.value = "lines";
      return;
    }
    const qty = numberOrNull(line.quantity);
    if (qty === null || qty <= 0) {
      localError.value = text(`第 ${rowNo} 行明细数量须大于 0`, `Quantity on line ${rowNo} must be greater than 0`);
      activeTab.value = "lines";
      return;
    }
    if (hasPurchase.value) {
      const price = numberOrNull(line.purchaseUnitPrice);
      const rate = numberOrNull(line.purchaseTaxRate) ?? 0;
      if (price === null || price < 0) {
        localError.value = text(`第 ${rowNo} 行明细请填写有效的采购含税单价`, `Enter valid purchase unit price on line ${rowNo}`);
        activeTab.value = "lines";
        return;
      }
      if (rate < 0 || rate >= 1) {
        localError.value = text(`第 ${rowNo} 行明细采购税率须在 [0, 1) 范围内`, `Purchase tax rate on line ${rowNo} must be in [0, 1)`);
        activeTab.value = "lines";
        return;
      }
    }
    if (hasSales.value) {
      const price = numberOrNull(line.salesUnitPrice);
      const rate = numberOrNull(line.salesTaxRate) ?? 0;
      if (price === null || price < 0) {
        localError.value = text(`第 ${rowNo} 行明细请填写有效的销售含税单价`, `Enter valid sales unit price on line ${rowNo}`);
        activeTab.value = "lines";
        return;
      }
      if (rate < 0 || rate >= 1) {
        localError.value = text(`第 ${rowNo} 行明细销售税率须在 [0, 1) 范围内`, `Sales tax rate on line ${rowNo} must be in [0, 1)`);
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
  <TabbedDetailTemplate master-data system-last>
    <template #header><slot name="header" :submit="submit" :term-open="termOpen" /></template>
    <template #content>
      <FloatingError :title="error || optionsError || localError" />
      <el-form class="detail-profile-form detail-border-label-form" label-position="top" :disabled="saving" @submit.prevent="submit">
        <el-card shadow="never" class="detail-section">
          <template #header><div class="detail-section-heading"><h2>{{ text("协议信息", "Agreement information") }}</h2></div></template>
          <div class="detail-field-grid">
            <el-form-item :label="text('协议编号', 'Agreement no.')" required>
              <CodingInput v-if="!id" v-model="draft.agreementNo" operation="SupplyAgreement.create" :max-length="64"
                :options="() => listCodingOptions('SupplyAgreement', 'agreementNo')"
                :issue="(key, requestId) => issueObjectCode('SupplyAgreement', key, requestId)"
                :error-text="requestErrorMessage" />
              <span v-else>{{ draft.agreementNo }}</span>
            </el-form-item>
            <el-form-item :label="text('对方协议号', 'Counterparty no.')">
              <el-input v-model="draft.counterAgreementNo" maxlength="64" />
            </el-form-item>
            <el-form-item :label="text('协议性质', 'Agreement nature')">
              <el-select v-model="draft.agreementNature" clearable>
                <el-option v-for="row in dictionary('agreementNature')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('贸易类型', 'Trade type')">
              <el-select v-model="draft.tradeType" clearable>
                <el-option v-for="row in dictionary('tradeType')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('签约类型', 'Signing type')">
              <el-select v-model="draft.signingType" clearable>
                <el-option v-for="row in dictionary('signingType')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('签约日期', 'Signing date')">
              <el-date-picker v-model="draft.signingDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="text('签约地点', 'Signing location')">
              <el-input v-model="draft.signingPlace" maxlength="200" />
            </el-form-item>
            <el-form-item :label="text('中标编号', 'Bid no.')">
              <el-input v-model="draft.bidNo" maxlength="64" />
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header><div class="detail-section-heading"><h2>{{ text("归属与协议方", "Ownership and parties") }}</h2></div></template>
          <div class="detail-field-grid">
            <el-form-item :label="text('法人组织', 'Legal entity')" required>
              <el-select v-model="draft.companyId" filterable clearable>
                <el-option v-for="row in legalEntities" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('业务部门', 'Department')" required>
              <el-select v-model="draft.departmentId" filterable clearable @change="handleDepartmentChange">
                <el-option v-for="row in departments" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('业务员', 'Staff member')" required>
              <el-select v-model="draft.staffId" filterable clearable>
                <el-option v-for="row in staff" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('核算组', 'Accounting group')">
              <AccountingGroupSelect
                v-model="draft.accountingGroupId"
                :department-id="draft.departmentId"
                :api="accountingGroupApi"
                :placeholder="text('选填；切换部门将带出默认核算组', 'Optional; defaults to department setting')"
              />
            </el-form-item>
            <el-form-item :label="text('协议方', 'Counterparty')" required>
              <el-select v-model="draft.counterpartyId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="hasPurchase" :label="text('供应商', 'Supplier')" required>
              <el-select v-model="draft.supplierId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item v-if="hasSales" :label="text('客户', 'Customer')" required>
              <el-select v-model="draft.customerId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header><div class="detail-section-heading"><h2>{{ text("有效期与币种", "Validity and currency") }}</h2></div></template>
          <div class="detail-field-grid">
            <el-form-item :label="text('生效日期', 'Effective date')">
              <el-date-picker v-model="draft.effectiveDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="text('失效日期', 'Expiry date')">
              <el-date-picker v-model="draft.expiryDate" type="date" value-format="YYYY-MM-DD" />
            </el-form-item>
            <el-form-item :label="text('原币', 'Currency')" required>
              <el-select v-model="draft.currency" filterable clearable>
                <el-option v-for="value in currencies" :key="value" :label="value" :value="value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('本币', 'Local currency')">
              <span>{{ localCurrency || "—" }}</span>
            </el-form-item>
            <el-form-item :label="text('本币汇率', 'Local rate')">
              <el-input-number v-if="!sameCurrency(localCurrency)" v-model="draft.localRate" :min="0" :precision="6" :step="0.000001" :controls="false" />
              <span v-else>1</span>
              <div v-if="localCurrencyWarning" class="el-form-item__error">{{ localCurrencyWarning }}</div>
            </el-form-item>
            <template v-if="reportCurrencies.report1">
              <el-form-item :label="text('报告币一', 'Reporting currency 1')"><span>{{ reportCurrencies.report1 }}</span></el-form-item>
              <el-form-item :label="text('报告币一汇率', 'Reporting rate 1')">
                <el-input-number v-if="!sameCurrency(reportCurrencies.report1)" v-model="draft.report1Rate" :min="0" :precision="6" :step="0.000001" :controls="false" />
                <span v-else>1</span>
              </el-form-item>
            </template>
            <template v-if="reportCurrencies.report2">
              <el-form-item :label="text('报告币二', 'Reporting currency 2')"><span>{{ reportCurrencies.report2 }}</span></el-form-item>
              <el-form-item :label="text('报告币二汇率', 'Reporting rate 2')">
                <el-input-number v-if="!sameCurrency(reportCurrencies.report2)" v-model="draft.report2Rate" :min="0" :precision="6" :step="0.000001" :controls="false" />
                <span v-else>1</span>
              </el-form-item>
            </template>
          </div>
        </el-card>

        <el-card shadow="never" class="detail-section">
          <template #header><div class="detail-section-heading"><h2>{{ text("佣金与备注", "Commission and notes") }}</h2></div></template>
          <div class="detail-field-grid">
            <el-form-item :label="text('付佣币种', 'Commission currency')">
              <el-select v-model="draft.commissionCurrency" filterable clearable>
                <el-option v-for="value in currencies" :key="value" :label="value" :value="value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('付佣依据', 'Commission basis')">
              <el-select v-model="draft.commissionBasis" clearable>
                <el-option v-for="row in dictionary('commissionBasis')" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('佣金比例', 'Commission rate')">
              <el-input-number v-model="draft.commissionRate" :min="0" :max="1" :precision="4" :step="0.0001" :controls="false" />
            </el-form-item>
            <el-form-item :label="text('付佣客户', 'Commission customer')">
              <el-select v-model="draft.commissionPartyId" filterable clearable>
                <el-option v-for="row in partners" :key="row.value" :label="row.label" :value="row.value" />
              </el-select>
            </el-form-item>
            <el-form-item :label="text('备注', 'Notes')" class="detail-field-wide">
              <el-input v-model="draft.remark" type="textarea" :rows="2" maxlength="1000" show-word-limit />
            </el-form-item>
            <el-form-item v-if="changing" :label="text('变更原因', 'Change reason')" class="detail-field-wide">
              <el-input v-model="draft.changeReason" type="textarea" :rows="2" maxlength="500" show-word-limit
                :placeholder="text('提交变更审批前必须填写', 'Required before submitting the change')" />
            </el-form-item>
          </div>
        </el-card>

      </el-form>
    </template>
    <template #tabs>
      <el-tabs v-model="activeTab" :inert="saving">
        <el-tab-pane :label="text('商品明细', 'Product lines')" name="lines" lazy>
          <VxeTable class="agreement-editor-subtable" :data="draft.lines" border="inner" size="small" :column-config="{ resizable: true }" max-height="420">
            <VxeColumn type="seq" :title="text('序号', 'No.')" width="70" />
            <VxeColumn field="productId" :title="text('商品 *', 'Product *')" min-width="180">
              <template #default="{ row }">
                <el-select v-model="row.productId" filterable clearable>
                  <el-option v-for="option in products" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="unitId" :title="text('单位 *', 'Unit *')" min-width="140">
              <template #default="{ row }">
                <el-select v-model="row.unitId" filterable clearable>
                  <el-option v-for="option in units" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="quantity" :title="text('数量 *', 'Quantity *')" min-width="135">
              <template #default="{ row }"><el-input-number v-model="row.quantity" :min="0" :precision="6" :step="0.000001" :controls="false" /></template>
            </VxeColumn>
            <VxeColumn v-if="type === 'TRIPARTITE'" field="customerId" :title="text('明细客户', 'Line customer')" min-width="180">
              <template #default="{ row }">
                <el-select v-model="row.customerId" filterable clearable :placeholder="text('默认继承主表客户', 'Inherits the header customer')">
                  <el-option v-for="option in partners" :key="option.value" :label="option.label" :value="option.value" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn v-if="hasPurchase" field="purchaseUnitPrice" :title="text('采购含税单价 *', 'Purchase unit price *')" min-width="155">
              <template #default="{ row }"><el-input-number v-model="row.purchaseUnitPrice" :min="0" :precision="6" :step="0.000001" :controls="false" /></template>
            </VxeColumn>
            <VxeColumn v-if="hasPurchase" field="purchaseTaxRate" :title="text('采购税率 [0,1) *', 'Purchase tax rate *')" min-width="145">
              <template #default="{ row }"><el-input-number v-model="row.purchaseTaxRate" :min="0" :max="0.9999" :precision="4" :step="0.0001" :controls="false" placeholder="0.13" /></template>
            </VxeColumn>
            <VxeColumn v-if="hasSales" field="salesUnitPrice" :title="text('销售含税单价 *', 'Sales unit price *')" min-width="155">
              <template #default="{ row }"><el-input-number v-model="row.salesUnitPrice" :min="0" :precision="6" :step="0.000001" :controls="false" /></template>
            </VxeColumn>
            <VxeColumn v-if="hasSales" field="salesTaxRate" :title="text('销售税率 [0,1) *', 'Sales tax rate *')" min-width="145">
              <template #default="{ row }"><el-input-number v-model="row.salesTaxRate" :min="0" :max="0.9999" :precision="4" :step="0.0001" :controls="false" placeholder="0.13" /></template>
            </VxeColumn>
            <VxeColumn field="remark" :title="text('备注', 'Notes')" min-width="160">
              <template #default="{ row }"><el-input v-model="row.remark" maxlength="500" /></template>
            </VxeColumn>
            <VxeColumn :title="text('操作', 'Actions')" width="90" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="danger" @click="removeLine(rowIndex)">
                  {{ text("移除", "Remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-operation="operation" @click="addLine">{{ text("新增明细", "Add line") }}</el-button>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="text('结算方式', 'Settlements')" name="settlements" lazy>
          <VxeTable class="agreement-editor-subtable" :data="draft.settlements" border="inner" size="small" :column-config="{ resizable: true }" max-height="320">
            <VxeColumn field="side" :title="text('侧别', 'Side')" min-width="120">
              <template #default="{ row }">
                <el-select v-model="row.side">
                  <el-option v-if="hasPurchase" value="PURCHASE" :label="text('采购', 'Purchase')" />
                  <el-option v-if="hasSales" value="SALES" :label="text('销售', 'Sales')" />
                </el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="timing" :title="text('结算时点', 'Timing')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.timing"><el-option v-for="option in dictionary('timing')" :key="option.value" :label="option.label" :value="option.value" /></el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="paymentMethod" :title="text('付款方式', 'Payment method')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.paymentMethod"><el-option v-for="option in dictionary('paymentMethod')" :key="option.value" :label="option.label" :value="option.value" /></el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="dueDateBasis" :title="text('到期依据', 'Due date basis')" min-width="145">
              <template #default="{ row }">
                <el-select v-model="row.dueDateBasis"><el-option v-for="option in dictionary('dueDateBasis')" :key="option.value" :label="option.label" :value="option.value" /></el-select>
              </template>
            </VxeColumn>
            <VxeColumn field="termDays" :title="text('账期天数', 'Term days')" min-width="130">
              <template #default="{ row }"><el-input-number v-model="row.termDays" :min="0" :precision="0" :controls="false" /></template>
            </VxeColumn>
            <VxeColumn field="expectedDate" :title="text('预计结算日期', 'Expected date')" min-width="170">
              <template #default="{ row }"><el-date-picker v-model="row.expectedDate" type="date" value-format="YYYY-MM-DD" /></template>
            </VxeColumn>
            <VxeColumn field="ratio" :title="text('结算比例', 'Ratio')" min-width="130">
              <template #default="{ row }"><el-input-number v-model="row.ratio" :min="0" :max="1" :precision="4" :step="0.0001" :controls="false" /></template>
            </VxeColumn>
            <VxeColumn field="remark" :title="text('备注', 'Notes')" min-width="160">
              <template #default="{ row }"><el-input v-model="row.remark" maxlength="500" /></template>
            </VxeColumn>
            <VxeColumn :title="text('操作', 'Actions')" width="90" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="danger" @click="removeSettlement(rowIndex)">
                  {{ text("移除", "Remove") }}
                </el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-if="hasPurchase" v-operation="operation" @click="addSettlement('PURCHASE')">
              {{ text("新增采购结算", "Add purchase settlement") }}
            </el-button>
            <el-button v-if="hasSales" v-operation="operation" @click="addSettlement('SALES')">
              {{ text("新增销售结算", "Add sales settlement") }}
            </el-button>
          </div>
        </el-tab-pane>
        <el-tab-pane :label="text('协议条款', 'Terms')" name="terms" lazy>
          <VxeTable :data="draft.terms" border="inner" size="small" :column-config="{ resizable: true }" max-height="320">
            <VxeColumn type="seq" :title="text('序号', 'No.')" width="70" />
            <VxeColumn field="termLevel" :title="text('层级', 'Level')" width="90" />
            <VxeColumn field="termNo" :title="text('条款编号', 'Term no.')" min-width="130" />
            <VxeColumn field="title" :title="text('标题', 'Title')" min-width="180" />
            <VxeColumn field="content" :title="text('条款正文', 'Content')" min-width="320" />
            <VxeColumn :title="text('操作', 'Actions')" width="150" fixed="right">
              <template #default="{ rowIndex }">
                <el-button v-operation="operation" link type="primary" @click="openTerm(rowIndex)">{{ text("编辑", "Edit") }}</el-button>
                <el-button v-operation="operation" link type="danger" @click="removeTerm(rowIndex)">{{ text("移除", "Remove") }}</el-button>
              </template>
            </VxeColumn>
          </VxeTable>
          <div class="agreement-editor-actions">
            <el-button v-operation="operation" @click="openTerm(-1)">{{ text("新增条款", "Add term") }}</el-button>
          </div>
        </el-tab-pane>
      </el-tabs>
      <ManagedDialog v-model="termOpen" :title="text('协议条款', 'Agreement term')" :busy="saving"
        :close-on-click-modal="false">
        <el-form class="business-border-label-form" label-position="top">
          <el-form-item :label="text('层级', 'Level')" required>
            <el-input-number v-model="termDraft.termLevel" :min="1" :max="5" :precision="0" />
          </el-form-item>
          <el-form-item :label="text('条款编号', 'Term no.')">
            <el-input v-model="termDraft.termNo" maxlength="32" />
          </el-form-item>
          <el-form-item :label="text('标题', 'Title')" required>
            <el-input v-model="termDraft.title" maxlength="200" />
          </el-form-item>
          <el-form-item :label="text('条款正文', 'Content')" required>
            <el-input v-model="termDraft.content" type="textarea" :rows="6" maxlength="20000" show-word-limit />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="operation" @click="termOpen = false">{{ text("取消", "Cancel") }}</el-button>
          <el-button v-operation="operation" type="primary" @click="saveTerm">{{ text("确定", "Confirm") }}</el-button>
        </template>
      </ManagedDialog>
    </template>
    <template v-if="$slots.system" #system><slot name="system" /></template>
  </TabbedDetailTemplate>
</template>

<style scoped>
.agreement-editor-actions { display: flex; flex-wrap: wrap; gap: 8px; padding-top: 8px; }
.agreement-editor-subtable :deep(.el-select),
.agreement-editor-subtable :deep(.el-input-number),
.agreement-editor-subtable :deep(.el-date-editor) {
  width: 100%;
}
</style>
