<script setup lang="ts">
import { BusinessWorkspace, FloatingError, localizedText, ManagedDialog, ManagementTable, type ManagementColumn } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";

/** 目录的新建配置，目标编码须实际接通执行器。 */
export interface ScheduledCatalogDraft {
  code: string;
  nameZh: string;
  nameEn: string;
  targetKey: string;
}

/** 修订号随启停或租户开放变更增加。 */
export interface ScheduledCatalogEntry {
  id: string;
  draft: ScheduledCatalogDraft;
  enabled: boolean;
  revision: number;
}

/** 平台定时任务目录管理接口契约，由宿主通过第一方 API 注入。 */
export interface ScheduledCatalogApi {
  list: (offset: number) => Promise<ScheduledCatalogEntry[]>;
  create: (draft: ScheduledCatalogDraft) => Promise<ScheduledCatalogEntry>;
  enable: (entry: ScheduledCatalogEntry) => Promise<ScheduledCatalogEntry>;
  tenants: (id: string) => Promise<string[]>;
  open: (entry: ScheduledCatalogEntry, tenant: string, open: boolean) => Promise<ScheduledCatalogEntry>;
  searchTenants: (query: string) => Promise<{ items: { id: string; name: string; enabled: boolean }[] }>;
}

/** 平台定时任务目录管理工作区：复用公共业务工作区与统一弹窗，禁止直接依赖宿主内部路径。 */
const props = defineProps<{
  api: ScheduledCatalogApi;
  errorText: (cause: unknown) => string;
}>();

const { t, locale } = useI18n();
const rows = ref<ScheduledCatalogEntry[]>([]);
const offset = ref(0);
const loading = ref(false);
const saving = ref(false);
const error = ref("");
const formError = ref("");
const createOpen = ref(false);
const tenantsOpen = ref(false);
const active = ref<ScheduledCatalogEntry>();
const opened = ref<string[]>([]);
const options = ref<{ id: string; name: string; enabled: boolean }[]>([]);
const tenant = ref("");
const code = ref("");
const nameZh = ref("");
const nameEn = ref("");
const targetKey = ref("system.database-check");
const tenantLoading = ref(false);
let queryEpoch = 0;

const title = computed(() => t("scheduledCatalog.title"));
const target = computed(() => t("scheduledCatalog.targetDbCheck"));
const snapshot = computed(() => t("scheduledCatalog.targetDailySnapshot"));
const columns = computed<ManagementColumn[]>(() => [
  { key: "code", label: t("scheduledCatalog.code") },
  { key: "name", label: t("scheduledCatalog.name") },
  { key: "target", label: t("scheduledCatalog.target") },
  { key: "state", label: t("scheduledCatalog.state") },
  { key: "operations", label: t("scheduledCatalog.actions"), minWidth: 150 }
]);

async function load() {
  loading.value = true;
  error.value = "";
  try {
    rows.value = await props.api.list(offset.value);
  } catch (failure) {
    error.value = props.errorText(failure);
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
    await props.api.create({
      code: code.value.trim(),
      nameZh: nameZh.value.trim(),
      nameEn: nameEn.value.trim(),
      targetKey: targetKey.value
    });
    createOpen.value = false;
    offset.value = 0;
    await load();
    ElMessage.success(t("scheduledCatalog.created"));
  } catch (failure) {
    formError.value = props.errorText(failure);
  } finally {
    saving.value = false;
  }
}

async function toggle(row: ScheduledCatalogEntry) {
  saving.value = true;
  error.value = "";
  try {
    await props.api.enable(row);
    await load();
    ElMessage.success(t("scheduledCatalog.statusUpdated"));
  } catch (failure) {
    error.value = props.errorText(failure);
  } finally {
    saving.value = false;
  }
}

async function searchTenants(query: string) {
  const epoch = ++queryEpoch;
  tenantLoading.value = true;
  try {
    const data = await props.api.searchTenants(query);
    if (epoch === queryEpoch) options.value = data.items;
  } catch (failure) {
    if (epoch === queryEpoch) formError.value = props.errorText(failure);
  } finally {
    if (epoch === queryEpoch) tenantLoading.value = false;
  }
}

async function showTenants(row: ScheduledCatalogEntry) {
  active.value = row;
  tenant.value = "";
  opened.value = [];
  options.value = [];
  formError.value = "";
  tenantsOpen.value = true;
  saving.value = true;
  try {
    opened.value = await props.api.tenants(row.id);
    await searchTenants("");
  } catch (failure) {
    formError.value = props.errorText(failure);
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
    const saved = await props.api.open(active.value, tenant.value, open);
    active.value = saved;
    await load();
    opened.value = await props.api.tenants(saved.id);
    ElMessage.success(t("scheduledCatalog.tenantAccessUpdated"));
  } catch (failure) {
    formError.value = props.errorText(failure);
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
          <el-button v-operation="'ScheduledTaskCatalog.create'" type="primary" @click="newEntry">{{ t("scheduledCatalog.new") }}</el-button>
        </template>
        <template #code="{ row }">{{ row.draft.code }}</template>
        <template #name="{ row }">{{ localizedText(locale, row.draft.nameZh, row.draft.nameEn) }}</template>
        <template #target="{ row }">{{ row.draft.targetKey === 'system.database-check' ? target : row.draft.targetKey === 'inventory.daily-snapshot' ? snapshot : row.draft.targetKey }}</template>
        <template #state="{ row }">
          <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'" effect="plain">
            {{ t(row.enabled ? "scheduledCatalog.enabled" : "scheduledCatalog.disabled") }}
          </el-tag>
        </template>
        <template #operations="{ row }">
          <el-button v-operation="'ScheduledTaskCatalog.enable'" link type="primary" :disabled="saving" @click="toggle(row)">
            {{ t(row.enabled ? "scheduledCatalog.disable" : "scheduledCatalog.enable") }}
          </el-button>
          <el-button v-operation="'ScheduledTaskCatalog.openTenants'" link type="primary" :disabled="saving" @click="showTenants(row)">
            {{ t("scheduledCatalog.tenantAccess") }}
          </el-button>
        </template>
        <template #pagination>
          <el-button v-operation="'ScheduledTaskCatalog.list'" :disabled="offset === 0 || loading" @click="offset -= 50; load()">{{ t("scheduledCatalog.previous") }}</el-button>
          <el-button v-operation="'ScheduledTaskCatalog.list'" :disabled="rows.length < 50 || loading" @click="offset += 50; load()">{{ t("scheduledCatalog.next") }}</el-button>
        </template>
      </ManagementTable>
      <ManagedDialog v-if="createOpen" v-model="createOpen" :title="t('scheduledCatalog.newEntryTitle')" :busy="saving">
        <FloatingError :title="formError" />
        <el-form label-position="top" @submit.prevent>
          <el-form-item :label="t('scheduledCatalog.code')" required><el-input v-model="code" maxlength="96"
            :placeholder="t('scheduledCatalog.codePlaceholder')" /></el-form-item>
          <el-form-item :label="t('scheduledCatalog.nameZh')" required><el-input v-model="nameZh" maxlength="120" /></el-form-item>
          <el-form-item :label="t('scheduledCatalog.nameEn')" required><el-input v-model="nameEn" maxlength="120" /></el-form-item>
          <el-form-item :label="t('scheduledCatalog.target')"><el-select v-model="targetKey">
              <el-option :label="target" value="system.database-check" />
              <el-option :label="snapshot" value="inventory.daily-snapshot" />
            </el-select></el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'ScheduledTaskCatalog.create'" type="primary" :loading="saving"
            :disabled="!code.trim() || !nameZh.trim() || !nameEn.trim()" @click="save">{{ t("scheduledCatalog.save") }}</el-button>
        </template>
      </ManagedDialog>
      <ManagedDialog v-if="tenantsOpen" v-model="tenantsOpen" :title="t('scheduledCatalog.tenantAccess')" :busy="saving">
        <FloatingError :title="formError" />
        <el-form label-position="top" @submit.prevent>
          <el-form-item :label="t('scheduledCatalog.tenant')">
            <el-select v-model="tenant" filterable remote :remote-method="searchTenants" :loading="tenantLoading" :disabled="saving">
              <el-option v-for="item in options" :key="item.id" :value="item.id" :label="item.name"
                :disabled="!item.enabled && !opened.includes(item.id)" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="tenant" :label="t('scheduledCatalog.accessStatus')">
            {{ t(opened.includes(tenant) ? "scheduledCatalog.open" : "scheduledCatalog.closed") }}
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'ScheduledTaskCatalog.setTenantOpen'" type="primary" :loading="saving"
            :disabled="!tenant" @click="changeOpening">
            {{ t(opened.includes(tenant) ? "scheduledCatalog.revokeAccess" : "scheduledCatalog.grantAccess") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>
  </BusinessWorkspace>
</template>
