<script setup lang="ts">
import { BusinessWorkspace, FloatingError, ManagedDialog, ManagementTable, type ManagementColumn } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { scheduledCatalogApi, type CatalogEntry } from "@/api/scheduledCatalog";
import { requestErrorMessage } from "@/utils/http";

const { locale } = useI18n();
const t = (zh: string, en: string) => locale.value.startsWith("zh") ? zh : en;
const rows = ref<CatalogEntry[]>([]);
const offset = ref(0);
const loading = ref(false);
const saving = ref(false);
const error = ref("");
const formError = ref("");
const createOpen = ref(false);
const tenantsOpen = ref(false);
const active = ref<CatalogEntry>();
const opened = ref<string[]>([]);
const options = ref<{ id: string; name: string; enabled: boolean }[]>([]);
const tenant = ref("");
const code = ref("");
const nameZh = ref("");
const nameEn = ref("");
const targetKey = ref("system.database-check");
const tenantLoading = ref(false);
let queryEpoch = 0;

const title = computed(() => t("任务目录", "Task catalog"));
const target = computed(() => t("数据库连接检查", "Database connectivity check"));
const snapshot = computed(() => t("库存日快照", "Daily inventory snapshot"));
const columns = computed<ManagementColumn[]>(() => [
  { key: "code", label: t("编码", "Code") },
  { key: "name", label: t("名称", "Name") },
  { key: "target", label: t("执行目标", "Execution target") },
  { key: "state", label: t("状态", "Status") },
  { key: "operations", label: t("操作", "Actions"), minWidth: 150 }
]);

async function load() {
  loading.value = true;
  error.value = "";
  try {
    rows.value = await scheduledCatalogApi.list(offset.value);
  } catch (failure) {
    error.value = requestErrorMessage(failure);
  } finally {
    loading.value = false;
  }
}

function newEntry() {
  code.value = "";
  nameZh.value = "";
  nameEn.value = "";
  targetKey.value = "system.database-check";
  formError.value = "";
  createOpen.value = true;
}

async function save() {
  saving.value = true;
  formError.value = "";
  try {
    await scheduledCatalogApi.create({code: code.value.trim(), nameZh: nameZh.value.trim(),
      nameEn: nameEn.value.trim(), targetKey: targetKey.value});
    createOpen.value = false;
    offset.value = 0;
    await load();
    ElMessage.success(t("已创建", "Created"));
  } catch (failure) {
    formError.value = requestErrorMessage(failure);
  } finally {
    saving.value = false;
  }
}

async function toggle(row: CatalogEntry) {
  saving.value = true;
  error.value = "";
  try {
    await scheduledCatalogApi.enable(row);
    await load();
    ElMessage.success(t("状态已更新", "Status updated"));
  } catch (failure) {
    error.value = requestErrorMessage(failure);
  } finally {
    saving.value = false;
  }
}

async function searchTenants(query: string) {
  const epoch = ++queryEpoch;
  tenantLoading.value = true;
  try {
    const data = await scheduledCatalogApi.searchTenants(query);
    if (epoch === queryEpoch) options.value = data.items;
  } catch (failure) {
    if (epoch === queryEpoch) formError.value = requestErrorMessage(failure);
  } finally {
    if (epoch === queryEpoch) tenantLoading.value = false;
  }
}

async function showTenants(row: CatalogEntry) {
  active.value = row;
  tenant.value = "";
  opened.value = [];
  options.value = [];
  formError.value = "";
  tenantsOpen.value = true;
  saving.value = true;
  try {
    opened.value = await scheduledCatalogApi.tenants(row.id);
    await searchTenants("");
  } catch (failure) {
    formError.value = requestErrorMessage(failure);
  } finally {
    saving.value = false;
  }
}

async function changeOpening() {
  if (!active.value || !tenant.value) return;
  saving.value = true;
  formError.value = "";
  try {
    const open = !opened.value.includes(tenant.value);
    const saved = await scheduledCatalogApi.open(active.value, tenant.value, open);
    active.value = saved;
    await load();
    opened.value = await scheduledCatalogApi.tenants(saved.id);
    ElMessage.success(t("开放状态已更新", "Tenant access updated"));
  } catch (failure) {
    formError.value = requestErrorMessage(failure);
  } finally {
    saving.value = false;
  }
}

onMounted(load);
</script>

<template>
  <BusinessWorkspace :title="title">
    <template #feedback><FloatingError :title="error" /></template>
    <template #data>
      <ManagementTable :title="title" :rows="rows" :columns="columns" :loading="loading" :busy="saving"
        :excel-export="false" row-key="id" embedded @refresh="load">
        <template #actions>
          <el-button v-operation="'ScheduledTaskCatalog.create'" type="primary" @click="newEntry">{{ t("新建", "New") }}</el-button>
        </template>
        <template #code="{ row }">{{ row.draft.code }}</template>
        <template #name="{ row }">{{ t(row.draft.nameZh, row.draft.nameEn) }}</template>
        <template #target="{ row }">{{ row.draft.targetKey === 'system.database-check' ? target : row.draft.targetKey === 'inventory.daily-snapshot' ? snapshot : row.draft.targetKey }}</template>
        <template #state="{ row }">
          <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'" effect="plain">
            {{ row.enabled ? t("已启用", "Enabled") : t("已停用", "Disabled") }}
          </el-tag>
        </template>
        <template #operations="{ row }">
          <el-button v-operation="'ScheduledTaskCatalog.enable'" link type="primary" :disabled="saving" @click="toggle(row)">
            {{ row.enabled ? t("停用", "Disable") : t("启用", "Enable") }}
          </el-button>
          <el-button v-operation="'ScheduledTaskCatalog.openTenants'" link type="primary" :disabled="saving" @click="showTenants(row)">
            {{ t("开放租户", "Tenant access") }}
          </el-button>
        </template>
        <template #pagination>
          <el-button v-operation="'ScheduledTaskCatalog.list'" :disabled="offset === 0 || loading" @click="offset -= 50; load()">{{ t("上一页", "Previous") }}</el-button>
          <el-button v-operation="'ScheduledTaskCatalog.list'" :disabled="rows.length < 50 || loading" @click="offset += 50; load()">{{ t("下一页", "Next") }}</el-button>
        </template>
      </ManagementTable>
      <ManagedDialog v-if="createOpen" v-model="createOpen" :title="t('新建目录项', 'New catalog entry')" :busy="saving">
        <FloatingError :title="formError" />
        <el-form label-position="top" @submit.prevent>
          <el-form-item :label="t('编码', 'Code')" required><el-input v-model="code" maxlength="96"
            :placeholder="t('小写字母或数字开头，如 daily-snapshot', 'Lowercase alphanumeric, e.g. daily-snapshot')" /></el-form-item>
          <el-form-item :label="t('中文名称', 'Chinese name')" required><el-input v-model="nameZh" maxlength="120" /></el-form-item>
          <el-form-item :label="t('英文名称', 'English name')" required><el-input v-model="nameEn" maxlength="120" /></el-form-item>
          <el-form-item :label="t('执行目标', 'Execution target')"><el-select v-model="targetKey">
              <el-option :label="target" value="system.database-check" />
              <el-option :label="snapshot" value="inventory.daily-snapshot" />
            </el-select></el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'ScheduledTaskCatalog.create'" type="primary" :loading="saving"
            :disabled="!code.trim() || !nameZh.trim() || !nameEn.trim()" @click="save">{{ t("保存", "Save") }}</el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog v-if="tenantsOpen" v-model="tenantsOpen" :title="t('开放租户', 'Tenant access')" :busy="saving">
        <FloatingError :title="formError" />
        <el-form label-position="top" @submit.prevent>
          <el-form-item :label="t('租户', 'Tenant')">
            <el-select v-model="tenant" filterable remote :remote-method="searchTenants" :loading="tenantLoading" :disabled="saving">
              <el-option v-for="item in options" :key="item.id" :value="item.id" :label="item.name"
                :disabled="!item.enabled && !opened.includes(item.id)" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="tenant" :label="t('开放状态', 'Access')">
            {{ opened.includes(tenant) ? t("已开放", "Open") : t("未开放", "Closed") }}
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'ScheduledTaskCatalog.setTenantOpen'" type="primary" :loading="saving"
            :disabled="!tenant" @click="changeOpening">
            {{ opened.includes(tenant) ? t("撤销开放", "Revoke access") : t("开放", "Grant access") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>
  </BusinessWorkspace>
</template>
