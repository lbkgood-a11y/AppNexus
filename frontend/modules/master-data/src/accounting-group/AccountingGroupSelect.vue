<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { AccountingGroupApi, AccountingGroupSelectableOption } from "./accountingGroup";

/**
 * 核算组选择器：按所属业务部门实时检索启用且已关联的核算组，默认项置顶，
 * 不含停用、未关联或权限范围外的核算组。
 */
const props = withDefaults(
  defineProps<{
    modelValue?: string;
    departmentId?: string;
    disabled?: boolean;
    placeholder?: string;
    fallbackLabel?: string;
    api: AccountingGroupApi;
  }>(),
  {
    modelValue: "",
    departmentId: "",
    disabled: false,
    placeholder: "",
    fallbackLabel: ""
  }
);

const { t } = useI18n();
const resolvedPlaceholder = computed(() => props.placeholder || t("accountingGroup.select.placeholder"));

const emit = defineEmits<{
  "update:modelValue": [value: string];
  "resolved-default": [option: AccountingGroupSelectableOption | null];
}>();

const loading = ref(false);
const options = ref<AccountingGroupSelectableOption[]>([]);
let seq = 0;

const selectedValue = computed({
  get: () => props.modelValue ?? "",
  set: (value: string) => emit("update:modelValue", value ?? "")
});

const displayOptions = computed(() => {
  const list = [...options.value];
  if (props.modelValue && !list.some(item => item.id === props.modelValue)) {
    list.unshift({
      id: props.modelValue,
      code: "",
      name: props.fallbackLabel || props.modelValue,
      organizationId: "",
      organizationName: null,
      parentId: null,
      path: props.fallbackLabel || props.modelValue,
      leaf: true,
      version: 0,
      departmentLinked: false,
      departmentDefault: false
    });
  }
  return list;
});

async function loadOptions(keyword = "") {
  const token = ++seq;
  loading.value = true;
  try {
    const res = await props.api.selectable({
      keyword: keyword.trim() || undefined,
      departmentId: props.departmentId || undefined,
      page: 1,
      size: 50
    });
    if (token === seq) {
      options.value = res.rows;
    }
  } catch {
    if (token === seq) {
      options.value = [];
    }
  } finally {
    if (token === seq) {
      loading.value = false;
    }
  }
}

watch(
  () => props.departmentId,
  () => {
    void loadOptions();
  }
);

onMounted(() => {
  void loadOptions();
});

defineExpose({
  reload: loadOptions
});
</script>

<template>
  <el-select
    v-model="selectedValue"
    :disabled="disabled"
    :placeholder="resolvedPlaceholder"
    :loading="loading"
    filterable
    remote
    clearable
    :remote-method="loadOptions"
    class="w-full"
    @focus="() => loadOptions()"
  >
    <el-option
      v-for="item in displayOptions"
      :key="item.id"
      :label="item.path ? `${item.code ? item.code + ' - ' : ''}${item.path}` : item.name"
      :value="item.id"
    >
      <span class="ag-opt-row">
        <span>{{ item.code ? `${item.code} ` : "" }}{{ item.path || item.name }}</span>
        <el-tag v-if="item.departmentDefault" size="small" type="success">{{ t("accountingGroup.select.defaultTag") }}</el-tag>
      </span>
    </el-option>
  </el-select>
</template>

<style scoped>
.ag-opt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
</style>
