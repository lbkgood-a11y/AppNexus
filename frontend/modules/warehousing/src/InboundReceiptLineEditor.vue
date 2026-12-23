<script setup lang="ts">
import { ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { FloatingError } from "@appnexus/ui";
import type { InboundDocumentsApi, ReceiptConversionOption, ReceiptReferences, ReceiptStorageOption } from "./inboundDocuments";

/** 入库明细字段组，复用授权来源和主数据读取并组装原单据命令。 */
const props = defineProps<{ noticeId?: string; steel: boolean; api: InboundDocumentsApi; errorText: (error: unknown) => string }>();
const { t } = useI18n();
interface Line {
  key: string;
  noticeLineId: string;
  area?: ReceiptStorageOption;
  location?: ReceiptStorageOption;
  conversion?: ReceiptConversionOption;
  areas: ReceiptStorageOption[];
  locations: ReceiptStorageOption[];
  conversions: ReceiptConversionOption[];
  areaRequest: number;
  locationRequest: number;
  unitRequest: number;
  error: string;
  batchNo: string;
  lpn: string;
  heatNo: string;
  material: string;
  specification: string;
  theoreticalKg: string;
}
const newLine = (noticeLineId = ""): Line => ({
  key: crypto.randomUUID(), noticeLineId, areas: [], locations: [], conversions: [],
  areaRequest: 0, locationRequest: 0, unitRequest: 0, error: "", batchNo: "",
  lpn: "", heatNo: "", material: "", specification: "", theoreticalKg: ""
});
const lines = ref<Line[]>([]);
const references = ref<ReceiptReferences>();
const loading = ref(false);
const error = ref("");
const steelFields = [
  ["lpn", "inboundExecution.receiptLines.lpn"], ["heatNo", "inboundExecution.receiptLines.heatNo"],
  ["specification", "inboundExecution.receiptLines.specification"], ["material", "inboundExecution.receiptLines.material"],
  ["theoreticalKg", "inboundExecution.receiptLines.theoreticalKg"]
] as const;
let revision = 0;

function failure(cause: unknown) {
  if (cause instanceof Error && cause.message === "INBOUND_RECEIPT_REFERENCES_UNAVAILABLE") {
    return t("inboundExecution.receiptLines.referencesUnavailable");
  }
  return props.errorText(cause) || t("inboundExecution.receiptLines.referencesLoadFailed");
}

watch(() => props.noticeId, async notice => {
  const generation = ++revision;
  lines.value = [];
  references.value = undefined;
  error.value = "";
  loading.value = !!notice;
  if (!notice) return;
  try {
    const result = await props.api.receiptReferences(notice);
    if (generation !== revision) return;
    references.value = result;
    addLine();
  } catch (cause) {
    if (generation === revision) error.value = failure(cause);
  } finally {
    if (generation === revision) loading.value = false;
  }
}, { immediate: true });

function addLine() {
  const only = references.value?.lines;
  lines.value.push(newLine(only?.length === 1 ? only[0].id : ""));
  const line = lines.value.at(-1)!;
  if (line.noticeLineId) void changeNoticeLine(line);
}

const sourceLine = (line: Line) => references.value?.lines.find(entry => entry.id === line.noticeLineId);
const needsConversion = (line: Line) => {
  const unit = sourceLine(line)?.unitId;
  return Boolean(unit && unit !== references.value?.kilogram.id);
};

async function changeNoticeLine(line: Line) {
  const request = ++line.unitRequest;
  line.conversion = undefined;
  line.conversions = [];
  line.error = "";
  const source = sourceLine(line);
  const kilogram = references.value?.kilogram;
  if (!source || !kilogram || !needsConversion(line)) return;
  try {
    const result = await props.api.conversionOptions(kilogram.id, source.unitId);
    if (request !== line.unitRequest) return;
    line.conversions = result;
    if (result.length === 1) line.conversion = result[0];
  } catch (cause) {
    if (request === line.unitRequest) line.error = failure(cause);
  }
}

async function searchStorage(line: Line, kind: "area" | "location", keyword: string) {
  const parent = kind === "area" ? references.value?.warehouse.code : line.area?.code;
  if (!parent) return;
  const sequence = kind === "area" ? "areaRequest" : "locationRequest";
  const request = ++line[sequence];
  line.error = "";
  try {
    const result = await props.api.storageOptions(kind,parent,keyword.trim());
    if (request !== line[sequence]) return;
    if (kind === "area") line.areas = result;
    else line.locations = result;
  } catch (cause) {
    if (request === line[sequence]) line.error = failure(cause);
  }
}

function changeArea(line: Line) {
  line.locationRequest++;
  line.location = undefined;
  line.locations = [];
}

/** 只提交选中的引用及其服务端版本，后端仍复核权限、数量和归属。 */
function payload(): Record<string, unknown> {
  const current = references.value;
  const missing = () => new Error(t("inboundExecution.receiptLines.incompleteLineError"));
  if (!current || !lines.value.length) throw missing();
  const lpns = new Set<string>();
  const items = lines.value.map(line => {
    if (!sourceLine(line) || !line.area || !line.location || !line.batchNo.trim()
      || (needsConversion(line) && !line.conversion)) throw missing();
    const shared = {
      noticeLineId: line.noticeLineId, batchNo: line.batchNo.trim(), kilogramUnitId: current.kilogram.id,
      position: {
        warehouseId: current.warehouse.id, areaId: line.area.id, locationId: line.location.id,
        warehouseVersion: current.warehouse.version, areaVersion: line.area.version, locationVersion: line.location.version
      },
      conversionRuleId: line.conversion?.id, conversionRuleVersion: line.conversion?.version
    };
    if (!props.steel) return shared;
    const { lpn, heatNo, material, specification, theoreticalKg } = line;
    if (![lpn, heatNo, material, specification].every(value => value.trim())
      || !/^\d{1,14}(\.\d{1,4})?$/.test(theoreticalKg) || !/[1-9]/.test(theoreticalKg)) {
      throw new Error(t("inboundExecution.receiptLines.incompleteLpnError"));
    }
    const key = lpn.trim().toUpperCase();
    if (lpns.has(key)) throw new Error(t("inboundExecution.receiptLines.duplicateLpnError"));
    lpns.add(key);
    return { ...shared, lpn: lpn.trim(), heatNo: heatNo.trim(), material: material.trim(), specification: specification.trim(), theoreticalKg };
  });
  return props.steel ? { lines: items } : items[0];
}

defineExpose({ payload });
</script>

<template>
  <section v-loading="loading" class="flex min-h-12 flex-col gap-3">
    <FloatingError :title="error" />
    <el-text v-if="!noticeId" type="info">{{ t("inboundExecution.receiptLines.selectTaskHint") }}</el-text>
    <template v-if="references">
      <el-form-item :label="t('inboundExecution.receiptLines.sourceWarehouse')">
        <el-input :model-value="references.warehouse.label" readonly />
      </el-form-item>
      <el-card v-for="(line, index) in lines" :key="line.key" shadow="never">
        <template v-if="steel" #header>
          <div class="flex items-center justify-between">
            <span>{{ t("inboundExecution.receiptLines.lpnLineTitle") }} {{ index + 1 }}</span>
            <el-button link type="danger" :disabled="lines.length === 1" @click="lines.splice(index,1)">
              {{ t("inboundExecution.receiptLines.remove") }}
            </el-button>
          </div>
        </template>
        <FloatingError :title="line.error" />
        <el-form-item :label="t('inboundExecution.receiptLines.noticeLine')" required>
          <el-select v-model="line.noticeLineId" filterable @change="changeNoticeLine(line)">
            <el-option v-for="item in references.lines" :key="item.id" :label="item.label" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('inboundExecution.receiptLines.area')" required>
          <el-select v-model="line.area" value-key="id" filterable remote clearable :remote-method="query => searchStorage(line,'area',query)"
            @visible-change="open => { if (open) void searchStorage(line,'area',''); }" @change="changeArea(line)">
            <el-option v-for="item in line.areas" :key="item.id" :label="item.label" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('inboundExecution.receiptLines.location')" required>
          <el-select v-model="line.location" value-key="id" filterable remote clearable :disabled="!line.area"
            :remote-method="query => searchStorage(line,'location',query)"
            @visible-change="open => { if (open) void searchStorage(line,'location',''); }">
            <el-option v-for="item in line.locations" :key="item.id" :label="item.label" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('inboundExecution.receiptLines.inventoryUnit')">
          <el-input :model-value="sourceLine(line)?.unitName" readonly />
        </el-form-item>
        <el-form-item v-if="needsConversion(line)" :label="t('inboundExecution.receiptLines.kgConversion')" required>
          <el-select v-model="line.conversion" value-key="id"
            :no-data-text="t('inboundExecution.receiptLines.noKgConversion')">
            <el-option v-for="item in line.conversions" :key="item.id" :label="item.label" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('inboundExecution.receiptLines.batchNo')" required>
          <el-input v-model.trim="line.batchNo" maxlength="64" />
        </el-form-item>
        <template v-if="steel">
          <el-form-item v-for="[key, labelKey] in steelFields" :key="key" :label="t(labelKey)" required>
            <el-input v-model.trim="line[key]" :maxlength="key === 'theoreticalKg' ? 19 : 64"
              :inputmode="key === 'theoreticalKg' ? 'decimal' : 'text'" />
          </el-form-item>
        </template>
      </el-card>
      <el-button v-if="steel" v-operation="'BulkWarehouseReceiptOrder.create_steel_draft'" type="primary" plain @click="addLine">{{ t("inboundExecution.receiptLines.addLpn") }}</el-button>
    </template>
  </section>
</template>
