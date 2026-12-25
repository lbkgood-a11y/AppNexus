<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox } from "element-plus";
import { AppPagination, FloatingError, InfoHint, ManagedDialog, ManagementTable, setErrorFeedback, type ManagementColumn } from "@appnexus/ui";
import { hasSetChanged, REASON_PRESET_KEYS } from "./authorizationUx";
import type { AuthorizationOption, RoleItem, SubjectGroupApi, SubjectGroupItem } from "./index";

/**
 * 租户用户组（含部门归类组）批量授角色管理面板；
 * 复用公共表格与弹窗组件，所有变更要求填写原因并由后端复核租户边界和乐观锁。
 */
const props = defineProps<{
  api: SubjectGroupApi;
  active: boolean;
  organizations: AuthorizationOption[];
  members: AuthorizationOption[];
  roles: RoleItem[];
  errorText: (error: unknown) => string;
}>();

const { t } = useI18n();
const query = ref("");
const submittedQuery = ref("");
const page = ref(1);
const total = ref(0);
const rows = ref<SubjectGroupItem[]>([]);
const loading = ref(false);
const saving = ref(false);
const error = ref("");

const formVisible = ref(false);
const editing = ref<SubjectGroupItem | null>(null);
const formCode = ref("");
const formName = ref("");
const formDescription = ref("");
const formOrgId = ref<string | null>(null);

const bindingVisible = ref(false);
const bindingGroup = ref<SubjectGroupItem | null>(null);
const initialMemberIds = ref<string[]>([]);
const initialRoleIds = ref<string[]>([]);
const bindingMemberIds = ref<string[]>([]);
const bindingRoleIds = ref<string[]>([]);
const bindingReason = ref("");
const bindingLoading = ref(false);

const membersChanged = computed(() => hasSetChanged(initialMemberIds.value, bindingMemberIds.value));
const rolesChanged = computed(() => hasSetChanged(initialRoleIds.value, bindingRoleIds.value));
const hasBindingChanges = computed(() => membersChanged.value || rolesChanged.value);

const columns = computed<ManagementColumn[]>(() => [
  { key: "code", prop: "code", label: t("authorizationCenter.groups.code"), minWidth: 140 },
  { key: "name", prop: "name", label: t("authorizationCenter.groups.name"), minWidth: 150 },
  { key: "organization", label: t("authorizationCenter.groups.organization"), minWidth: 150 },
  { key: "enabled", label: t("roleManagement.status"), width: 96 },
  { key: "counts", label: t("authorizationCenter.groups.summary"), minWidth: 150 },
  { key: "operations", label: t("tenant.operation"), minWidth: 260 }
]);

function orgName(id?: string | null): string {
  if (!id) return "—";
  return props.organizations.find(o => o.id === id)?.name ?? id;
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const result = await props.api.list(submittedQuery.value, undefined, page.value, 20);
    rows.value = result.items;
    total.value = result.total;
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    loading.value = false;
  }
}

function search(reset = false) {
  if (reset) query.value = "";
  submittedQuery.value = query.value.trim();
  page.value = 1;
  void load();
}

function openCreate() {
  editing.value = null;
  formCode.value = "";
  formName.value = "";
  formDescription.value = "";
  formOrgId.value = null;
  formVisible.value = true;
}

function openEdit(row: SubjectGroupItem) {
  editing.value = row;
  formCode.value = row.code;
  formName.value = row.name;
  formDescription.value = row.description ?? "";
  formOrgId.value = row.organizationId ?? null;
  formVisible.value = true;
}

async function submitForm() {
  if (saving.value || !formName.value.trim() || (!editing.value && !formCode.value.trim())) return;
  saving.value = true;
  try {
    if (editing.value) {
      await props.api.update(editing.value.id, {
        name: formName.value.trim(),
        description: formDescription.value.trim(),
        organizationId: formOrgId.value || null,
        version: editing.value.version
      });
    } else {
      await props.api.create({
        code: formCode.value.trim(),
        name: formName.value.trim(),
        description: formDescription.value.trim(),
        organizationId: formOrgId.value || null
      });
    }
    formVisible.value = false;
    ElMessage.success(t("authorizationCenter.saved"));
    await load();
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

async function toggleStatus(row: SubjectGroupItem) {
  if (saving.value) return;
  const next = !row.enabled;
  const promptResult = await ElMessageBox.prompt(
    t(next ? "authorizationCenter.groups.enableConfirm" : "authorizationCenter.groups.disableConfirm", { name: row.name }),
    t("authorizationCenter.subjectGroups"),
    {
      type: next ? "info" : "warning",
      confirmButtonText: t("organization.save"),
      cancelButtonText: t("organization.cancel"),
      inputPlaceholder: t("authorizationCenter.reason"),
      inputValidator: value => (Boolean(value?.trim()) && value.trim().length <= 500) || t("authorizationCenter.reasonRequired")
    }
  ).catch(() => null);
  if (!promptResult) return;
  saving.value = true;
  try {
    await props.api.setStatus(row.id, { enabled: next, version: row.version, reason: promptResult.value.trim() });
    ElMessage.success(t("authorizationCenter.saved"));
    await load();
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

async function removeGroup(row: SubjectGroupItem) {
  if (saving.value) return;
  const promptResult = await ElMessageBox.prompt(
    t("authorizationCenter.groups.deleteConfirm", { name: row.name }),
    t("authorizationCenter.subjectGroups"),
    {
      type: "warning",
      confirmButtonText: t("authorizationCenter.rules.remove"),
      cancelButtonText: t("organization.cancel"),
      inputPlaceholder: t("authorizationCenter.reason"),
      inputValidator: value => (Boolean(value?.trim()) && value.trim().length <= 500) || t("authorizationCenter.reasonRequired")
    }
  ).catch(() => null);
  if (!promptResult) return;
  saving.value = true;
  try {
    await props.api.remove(row.id, { version: row.version, reason: promptResult.value.trim() });
    ElMessage.success(t("authorizationCenter.saved"));
    await load();
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

async function openBindings(row: SubjectGroupItem) {
  bindingGroup.value = row;
  initialMemberIds.value = [];
  initialRoleIds.value = [];
  bindingMemberIds.value = [];
  bindingRoleIds.value = [];
  bindingReason.value = "";
  bindingVisible.value = true;
  bindingLoading.value = true;
  try {
    const detail = await props.api.detail(row.id);
    bindingGroup.value = detail.group;
    initialMemberIds.value = [...detail.memberIds];
    initialRoleIds.value = [...detail.roleIds];
    bindingMemberIds.value = [...detail.memberIds];
    bindingRoleIds.value = [...detail.roleIds];
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
    bindingVisible.value = false;
  } finally {
    bindingLoading.value = false;
  }
}

function selectAllCandidateMembers() {
  bindingMemberIds.value = props.members.slice(0, 500).map(item => item.id);
}

/**
 * 仅提交实际发生变化的成员或角色集合，并在每步成功后立即回写最新乐观锁 version；
 * 防止第一步成功、第二步失败后再次点击保存发生版本冲突。
 */
async function saveBindings() {
  if (!bindingGroup.value || !hasBindingChanges.value || !bindingReason.value.trim() || saving.value) return;
  saving.value = true;
  try {
    const reason = bindingReason.value.trim();
    if (membersChanged.value) {
      const afterMembers = await props.api.replaceMembers(bindingGroup.value.id, {
        ids: [...bindingMemberIds.value],
        version: bindingGroup.value.version,
        reason
      });
      bindingGroup.value = afterMembers.group;
      initialMemberIds.value = [...afterMembers.memberIds];
      bindingMemberIds.value = [...afterMembers.memberIds];
    }
    if (rolesChanged.value) {
      const afterRoles = await props.api.replaceRoles(bindingGroup.value.id, {
        ids: [...bindingRoleIds.value],
        version: bindingGroup.value.version,
        reason
      });
      bindingGroup.value = afterRoles.group;
      initialRoleIds.value = [...afterRoles.roleIds];
      bindingRoleIds.value = [...afterRoles.roleIds];
    }
    bindingVisible.value = false;
    ElMessage.success(t("authorizationCenter.saved"));
    await load();
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

watch(() => props.active, active => {
  if (active) void load();
});
onMounted(() => {
  if (props.active) void load();
});
defineExpose({ canLeave: async () => !saving.value });
</script>

<template>
  <section class="subject-groups">
    <div class="groups-heading">
      <strong>{{ t("authorizationCenter.subjectGroups") }}<InfoHint :content="t('authorizationCenter.groups.hint')" /></strong>
      <el-button type="primary" :disabled="loading || saving" @click="openCreate">{{ t("authorizationCenter.groups.create") }}</el-button>
    </div>
    <FloatingError v-if="error" :title="error" scope="subject-groups" type="error" :closable="false" show-icon />
    <el-form inline class="groups-search query-border-label-form" @submit.prevent="search()">
      <el-form-item :label="t('authorizationCenter.groups.search')"><el-input v-model="query" clearable :maxlength="100" /></el-form-item>
      <el-form-item class="management-filter-actions">
        <el-button type="primary" native-type="submit" :disabled="loading">{{ t("authorizationCenter.search") }}</el-button>
        <el-button :disabled="loading" @click="search(true)">{{ t("authorizationCenter.reset") }}</el-button>
      </el-form-item>
    </el-form>
    <ManagementTable class="groups-table" :title="t('authorizationCenter.subjectGroups')" :rows="rows" :columns="columns" :total="total" :loading="loading" :busy="saving" fit-height embedded @refresh="load">
      <template #organization="{ row }">{{ orgName(row.organizationId) }}</template>
      <template #enabled="{ row }">
        <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">{{ t(row.enabled ? "roleManagement.statuses.ENABLED" : "roleManagement.statuses.DISABLED") }}</el-tag>
      </template>
      <template #counts="{ row }">{{ t("authorizationCenter.groups.counts", { members: row.memberCount, roles: row.roleCount }) }}</template>
      <template #operations="{ row }">
        <el-button link type="primary" :disabled="saving" @click="openBindings(row)">{{ t("authorizationCenter.groups.configureBindings") }}</el-button>
        <el-button link type="primary" :disabled="saving" @click="openEdit(row)">{{ t("authorizationCenter.groups.edit") }}</el-button>
        <el-button link :type="row.enabled ? 'warning' : 'success'" :disabled="saving" @click="toggleStatus(row)">{{ t(row.enabled ? "authorizationCenter.groups.disable" : "authorizationCenter.groups.enable") }}</el-button>
        <el-button link type="danger" :disabled="saving" @click="removeGroup(row)">{{ t("authorizationCenter.rules.remove") }}</el-button>
      </template>
      <template #pagination>
        <AppPagination v-model:current-page="page" :page-size="20" :total="total" :disabled="loading" @current-change="load" />
      </template>
    </ManagementTable>

    <ManagedDialog v-model="formVisible" :title="t(editing ? 'authorizationCenter.groups.edit' : 'authorizationCenter.groups.create')" width="min(520px, calc(100vw - 32px))" :close-on-click-modal="false">
      <el-form label-position="top" class="business-border-label-form" @submit.prevent="submitForm">
        <el-form-item :label="t('authorizationCenter.groups.code')" required>
          <el-input v-model="formCode" :disabled="!!editing || saving" :maxlength="64" />
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.groups.name')" required>
          <el-input v-model="formName" :disabled="saving" :maxlength="128" />
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.groups.organization')">
          <el-select v-model="formOrgId" clearable filterable :disabled="saving" style="width:100%">
            <el-option v-for="org in organizations" :key="org.id" :value="org.id" :label="org.name" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.groups.description')">
          <el-input v-model="formDescription" type="textarea" :rows="2" :maxlength="500" :disabled="saving" />
        </el-form-item>
        <div class="group-dialog-actions">
          <el-button :disabled="saving" @click="formVisible = false">{{ t("organization.cancel") }}</el-button>
          <el-button type="primary" :loading="saving" :disabled="!formName.trim() || (!editing && !formCode.trim())" @click="submitForm">{{ t("organization.save") }}</el-button>
        </div>
      </el-form>
    </ManagedDialog>

    <ManagedDialog v-model="bindingVisible" :title="t('authorizationCenter.groups.configureBindings') + (bindingGroup ? ' · ' + bindingGroup.name : '')" width="min(680px, calc(100vw - 32px))" :close-on-click-modal="false">
      <el-form v-loading="bindingLoading" label-position="top" class="business-border-label-form" @submit.prevent="saveBindings">
        <el-form-item :label="t('authorizationCenter.groups.members')">
          <div class="binding-member-toolbar">
            <span class="binding-counter">{{ t("authorizationCenter.groupsMemberCounter", { count: bindingMemberIds.length }) }}</span>
            <div class="binding-member-actions">
              <el-button link type="primary" size="small" :disabled="saving || !members.length" @click="selectAllCandidateMembers">{{ t("authorizationCenter.groupsSelectAllMembers") }}</el-button>
              <el-button link type="info" size="small" :disabled="saving || !bindingMemberIds.length" @click="bindingMemberIds = []">{{ t("authorizationCenter.groupsClearMembers") }}</el-button>
            </div>
          </div>
          <el-select
            v-model="bindingMemberIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :max-collapse-tags="6"
            :multiple-limit="500"
            :disabled="saving"
            style="width:100%"
          >
            <el-option v-for="member in members" :key="member.id" :value="member.id" :label="member.name" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.groups.roles')">
          <el-select
            v-model="bindingRoleIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :max-collapse-tags="6"
            :multiple-limit="100"
            :disabled="saving"
            style="width:100%"
          >
            <el-option v-for="role in roles" :key="role.id" :value="role.id" :label="role.name + ' (' + role.code + ')'" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.reason')" required>
          <el-input v-model="bindingReason" :maxlength="500" clearable show-word-limit :disabled="saving" />
          <div class="reason-presets">
            <span class="reason-presets-label">{{ t("authorizationCenter.reasonPresetsLabel") }}</span>
            <el-button
              v-for="preset in REASON_PRESET_KEYS"
              :key="preset"
              size="small"
              plain
              :disabled="saving"
              @click="bindingReason = t('authorizationCenter.reasonPresets.' + preset)"
            >
              {{ t("authorizationCenter.reasonPresets." + preset) }}
            </el-button>
          </div>
        </el-form-item>
        <div class="group-dialog-actions">
          <span v-if="!hasBindingChanges && !bindingLoading" class="binding-no-change">{{ t("authorizationCenter.groupsNoBindingChange") }}</span>
          <el-button :disabled="saving" @click="bindingVisible = false">{{ t("organization.cancel") }}</el-button>
          <el-button type="primary" :loading="saving" :disabled="!hasBindingChanges || !bindingReason.trim()" @click="saveBindings">{{ t("organization.save") }}</el-button>
        </div>
      </el-form>
    </ManagedDialog>
  </section>
</template>

<style scoped>
.subject-groups { display: flex; flex-direction: column; flex: 1; min-height: 0; min-width: 0; gap: var(--app-section-gap, 8px); padding: var(--app-content-padding, 8px); }
.groups-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.groups-search { display: flex; flex-wrap: wrap; gap: 8px; padding: var(--app-content-padding, 8px); background: var(--el-fill-color-lighter); border-radius: var(--el-border-radius-base); }
.groups-search .el-form-item { margin: 0; }
.groups-search .management-filter-actions { margin-left: auto; }
.groups-table { flex: 1; min-height: 240px; }
.binding-member-toolbar { display: flex; align-items: center; justify-content: space-between; width: 100%; margin-bottom: 6px; gap: 8px; flex-wrap: wrap; }
.binding-counter { font-size: 12px; color: var(--el-text-color-secondary); }
.binding-member-actions { display: flex; align-items: center; gap: 4px; }
.reason-presets { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 6px; }
.reason-presets-label { font-size: 12px; color: var(--el-text-color-secondary); }
.group-dialog-actions { display: flex; align-items: center; justify-content: flex-end; gap: 8px; margin-top: 12px; }
.binding-no-change { margin-right: auto; font-size: 12px; color: var(--el-text-color-secondary); }
</style>
