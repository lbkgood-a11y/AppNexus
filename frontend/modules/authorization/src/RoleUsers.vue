<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage } from "element-plus";
import { AppPagination, ManagedDialog, ManagementTable, setErrorFeedback, type ManagementColumn } from "@appnexus/ui";
import { REASON_PRESET_KEYS } from "./authorizationUx";
import type { AuthorizationSubject, RoleSubjectItem, SubjectAuthorizationApi } from "./index";

/**
 * 当前角色的用户加入及移除入口；
 * 优先使用服务端角色成员分页接口消除全目录 N+1 风暴，并支持勾选批量加入/移出角色及常用原因预设。
 */
const props = defineProps<{
  roleId: string;
  roleName: string;
  active: boolean;
  api: SubjectAuthorizationApi;
  errorText: (error: unknown) => string;
}>();
const emit = defineEmits<{ inspectSubject: [subject: AuthorizationSubject] }>();
const { t } = useI18n();
const query = ref("");
const submittedQuery = ref("");
const page = ref(1);
const memberPage = ref(1);
const loading = ref(false);
const saving = ref(false);
const rows = ref<(AuthorizationSubject & { assigned: boolean })[]>([]);
const total = ref(0);
const roleMembers = ref<RoleSubjectItem[]>([]);
const roleMembersTotal = ref(0);
const selectedToAddIds = ref<string[]>([]);
const selectedToRemoveIds = ref<string[]>([]);

const confirmVisible = ref(false);
const confirmAssign = ref(true);
const confirmTargets = ref<AuthorizationSubject[]>([]);
const confirmReason = ref("");

const usesServerRoleMembers = computed(() => typeof props.api.roleMembers === "function");
const filteredRows = computed(() => {
  const keyword = submittedQuery.value.toLowerCase();
  return rows.value.filter(row => [row.name, row.detail ?? ""].some(value => value.toLowerCase().includes(keyword)));
});
const visibleRows = computed(() => (usesServerRoleMembers.value ? rows.value : filteredRows.value.slice((page.value - 1) * 20, page.value * 20)));
const displayTotal = computed(() => (usesServerRoleMembers.value ? total.value : filteredRows.value.length));
/** 已加入列表基于服务端角色成员分页（或在旧模拟端口下回退完整目录过滤）。 */
const visibleMembers = computed(() =>
  usesServerRoleMembers.value ? roleMembers.value : rows.value.filter(row => row.assigned).slice((memberPage.value - 1) * 20, memberPage.value * 20)
);
const displayMembersTotal = computed(() => (usesServerRoleMembers.value ? roleMembersTotal.value : rows.value.filter(row => row.assigned).length));

const addableVisibleRows = computed(() => visibleRows.value.filter(row => !row.assigned && row.enabled !== false));
const allVisibleAddableSelected = computed(
  () => addableVisibleRows.value.length > 0 && addableVisibleRows.value.every(row => selectedToAddIds.value.includes(row.id))
);
const someVisibleAddableSelected = computed(
  () => !allVisibleAddableSelected.value && addableVisibleRows.value.some(row => selectedToAddIds.value.includes(row.id))
);

const allVisibleMembersSelected = computed(
  () => visibleMembers.value.length > 0 && visibleMembers.value.every(row => selectedToRemoveIds.value.includes(row.id))
);
const someVisibleMembersSelected = computed(
  () => !allVisibleMembersSelected.value && visibleMembers.value.some(row => selectedToRemoveIds.value.includes(row.id))
);

let requestVersion = 0;
const allUsersColumns = computed<ManagementColumn[]>(() => [
  { key: "select", label: t("authorizationCenter.fieldSelect"), width: 56 },
  { key: "name", prop: "name", label: t("authorizationCenter.subject"), minWidth: 160 },
  { key: "detail", prop: "detail", label: t("authorizationCenter.account"), minWidth: 140 },
  { key: "operations", label: t("tenant.operation"), minWidth: 200 }
]);
const memberColumns = computed<ManagementColumn[]>(() => [
  { key: "select", label: t("authorizationCenter.fieldSelect"), width: 56 },
  { key: "name", prop: "name", label: t("authorizationCenter.subject"), minWidth: 160 },
  { key: "detail", prop: "detail", label: t("authorizationCenter.account"), minWidth: 140 },
  { key: "operations", label: t("tenant.operation"), minWidth: 220 }
]);

function toggleSelectAllAddable(checked: boolean) {
  const ids = addableVisibleRows.value.map(row => row.id);
  selectedToAddIds.value = checked
    ? [...new Set([...selectedToAddIds.value, ...ids])]
    : selectedToAddIds.value.filter(id => !ids.includes(id));
}

function toggleAddRow(id: string, checked: boolean) {
  selectedToAddIds.value = checked
    ? [...new Set([...selectedToAddIds.value, id])]
    : selectedToAddIds.value.filter(item => item !== id);
}

function toggleSelectAllMembers(checked: boolean) {
  const ids = visibleMembers.value.map(row => row.id);
  selectedToRemoveIds.value = checked
    ? [...new Set([...selectedToRemoveIds.value, ...ids])]
    : selectedToRemoveIds.value.filter(id => !ids.includes(id));
}

function toggleRemoveRow(id: string, checked: boolean) {
  selectedToRemoveIds.value = checked
    ? [...new Set([...selectedToRemoveIds.value, id])]
    : selectedToRemoveIds.value.filter(item => item !== id);
}

/**
 * 优先走服务端角色成员分页与当前页目录拉取，仅查询当前可见页（≤20 条）的角色归属，消除 O(N) 请求风暴。
 */
async function load() {
  const request = ++requestVersion;
  selectedToAddIds.value = [];
  selectedToRemoveIds.value = [];
  if (!props.roleId) {
    rows.value = [];
    total.value = 0;
    roleMembers.value = [];
    roleMembersTotal.value = 0;
    loading.value = false;
    return;
  }
  loading.value = true;
  try {
    const role = props.roleId;
    if (props.api.roleMembers) {
      const [memberResult, subjectResult] = await Promise.all([
        props.api.roleMembers(role, memberPage.value, "", 20),
        props.api.subjects(page.value, submittedQuery.value)
      ]);
      if (request !== requestVersion) return;
      roleMembers.value = memberResult.items;
      roleMembersTotal.value = memberResult.total;
      const knownInRole = new Set(memberResult.items.map(item => item.id));
      const pageRows = await Promise.all(
        subjectResult.items.map(async item => {
          if (knownInRole.has(item.id)) return { ...item, assigned: true };
          if (memberResult.total <= memberResult.items.length) return { ...item, assigned: false };
          return { ...item, assigned: (await props.api.assignment(item.id)).roleIds.includes(role) };
        })
      );
      if (request !== requestVersion) return;
      rows.value = pageRows;
      total.value = subjectResult.total;
      return;
    }
    const items: (AuthorizationSubject & { assigned: boolean })[] = [];
    for (let current = 1; ; current++) {
      const result = await props.api.subjects(current, "");
      if (request !== requestVersion) return;
      if (!result.items.length && items.length < result.total) throw new Error(t("authorizationCenter.roleUserListChanged"));
      const batch = await Promise.all(
        result.items.map(async item => ({ ...item, assigned: (await props.api.assignment(item.id)).roleIds.includes(role) }))
      );
      if (request !== requestVersion) return;
      items.push(...batch);
      if (items.length >= result.total) break;
    }
    rows.value = items;
    total.value = items.length;
    page.value = Math.min(page.value, Math.max(1, Math.ceil(filteredRows.value.length / 20)));
    memberPage.value = Math.min(memberPage.value, Math.max(1, Math.ceil(displayMembersTotal.value / 20)));
  } catch (cause) {
    if (request === requestVersion) {
      rows.value = [];
      roleMembers.value = [];
      await setErrorFeedback(ref(""), props.errorText(cause));
    }
  } finally {
    if (request === requestVersion) loading.value = false;
  }
}

function openMembershipConfirm(targets: AuthorizationSubject[], assigned: boolean) {
  if (saving.value || loading.value || !props.roleId) return;
  const validTargets = assigned ? targets.filter(row => row.enabled !== false) : targets;
  if (!validTargets.length) return;
  confirmTargets.value = validTargets;
  confirmAssign.value = assigned;
  confirmReason.value = "";
  confirmVisible.value = true;
}

function openBatchAdd() {
  const targets = addableVisibleRows.value.filter(row => selectedToAddIds.value.includes(row.id));
  openMembershipConfirm(targets, true);
}

function openBatchRemove() {
  const targets = visibleMembers.value.filter(row => selectedToRemoveIds.value.includes(row.id));
  openMembershipConfirm(targets, false);
}

/**
 * 逐人读取实时角色快照与并发版本后提交变更，确保每条记录的乐观锁与审计日志严格生效。
 */
async function submitMembershipChange() {
  const reason = confirmReason.value.trim();
  if (saving.value || !props.roleId || !confirmTargets.value.length || !reason) return;
  saving.value = true;
  const role = props.roleId;
  const assigned = confirmAssign.value;
  let succeeded = 0;
  let failed = 0;
  let lastError: unknown = null;
  try {
    for (const row of confirmTargets.value) {
      try {
        const assignment = await props.api.assignment(row.id);
        if (assignment.roleIds.includes(role) !== assigned) {
          const ids = assigned ? [...assignment.roleIds, role] : assignment.roleIds.filter(id => id !== role);
          await props.api.replace(row.id, { ids, version: assignment.authorityVersion, reason });
        }
        succeeded += 1;
      } catch (cause) {
        failed += 1;
        lastError = cause;
      }
    }
    confirmVisible.value = false;
    if (failed === 0) {
      ElMessage.success(t("authorizationCenter.saved"));
    } else if (succeeded > 0) {
      ElMessage.warning(t("authorizationCenter.batchPartialResult", { succeeded, failed }));
    } else if (lastError) {
      await setErrorFeedback(ref(""), props.errorText(lastError));
    }
    await load();
  } finally {
    saving.value = false;
  }
}

function search(reset = false) {
  if (reset) query.value = "";
  submittedQuery.value = query.value.trim();
  page.value = 1;
  if (usesServerRoleMembers.value && props.active) void load();
}

watch(
  [() => props.roleId, () => props.active],
  () => {
    if (props.active) {
      page.value = 1;
      memberPage.value = 1;
      void load();
    }
  },
  { immediate: true }
);
watch([page, memberPage], () => {
  if (usesServerRoleMembers.value && props.active) void load();
});
onBeforeUnmount(() => {
  ++requestVersion;
});
/** 父级切换角色或离开路由时必须等待写入完成，防止确认中的角色上下文变化。 */
defineExpose({ canLeave: async () => !saving.value });
const saveOperation = computed(() => (location.hash.includes("/platform/") ? "Account.rolesReplace" : "TenantMember.rolesReplace"));
const confirmMessage = computed(() => {
  if (confirmTargets.value.length === 1) {
    return t(confirmAssign.value ? "authorizationCenter.addRoleUserConfirm" : "authorizationCenter.removeRoleUserConfirm", {
      user: confirmTargets.value[0].name,
      role: props.roleName
    });
  }
  return t(confirmAssign.value ? "authorizationCenter.batchAddConfirm" : "authorizationCenter.batchRemoveConfirm", {
    count: confirmTargets.value.length,
    role: props.roleName
  });
});
</script>

<template>
  <section class="role-users">
    <div class="role-users-context"><strong>{{ roleName || "—" }}</strong></div>
    <el-form inline class="role-users-search query-border-label-form" @submit.prevent="search()">
      <el-form-item :label="t('authorizationCenter.subjectQuery')"><el-input v-model="query" clearable :maxlength="100" /></el-form-item>
      <el-form-item class="management-filter-actions">
        <el-button type="primary" native-type="submit" :disabled="loading || saving">{{ t("authorizationCenter.search") }}</el-button>
        <el-button :disabled="loading || saving" @click="search(true)">{{ t("authorizationCenter.reset") }}</el-button>
      </el-form-item>
    </el-form>

    <ManagementTable class="role-users-table" :title="t('authorizationCenter.allUsers')" :rows="visibleRows" :columns="allUsersColumns" :total="displayTotal" :loading="loading" :busy="saving" embedded @refresh="load">
      <template #actions>
        <el-checkbox
          :model-value="allVisibleAddableSelected"
          :indeterminate="someVisibleAddableSelected"
          :disabled="loading || saving || !addableVisibleRows.length"
          @change="value => toggleSelectAllAddable(Boolean(value))"
        >
          {{ t("authorizationCenter.fieldSelect") }}
        </el-checkbox>
        <el-button
          v-operation="saveOperation"
          type="primary"
          size="small"
          :disabled="saving || loading || !roleId || !selectedToAddIds.length"
          @click="openBatchAdd"
        >
          {{ t("authorizationCenter.batchAddSelected", { count: selectedToAddIds.length }) }}
        </el-button>
      </template>
      <template #select="{ row }">
        <el-checkbox
          :model-value="selectedToAddIds.includes(row.id)"
          :disabled="saving || loading || row.assigned || row.enabled === false"
          :aria-label="row.name"
          @change="value => toggleAddRow(row.id, Boolean(value))"
        />
      </template>
      <template #operations="{ row }">
        <el-tag class="app-status-tag" v-if="row.assigned" type="success">{{ t("authorizationCenter.inRole") }}</el-tag>
        <el-button
          v-else
          v-operation="saveOperation"
          link
          type="primary"
          :disabled="saving || loading || !roleId || row.enabled === false"
          @click="openMembershipConfirm([row], true)"
        >
          {{ t("authorizationCenter.addToRole") }}
        </el-button>
      </template>
      <template #pagination>
        <AppPagination v-model:current-page="page" :page-size="20" :total="displayTotal" :disabled="loading || saving" />
      </template>
    </ManagementTable>

    <ManagementTable class="role-users-table role-members-table" :title="t('authorizationCenter.currentRoleUsers')" :rows="visibleMembers" :columns="memberColumns" :total="displayMembersTotal" :loading="loading" :busy="saving" embedded @refresh="load">
      <template #actions>
        <el-checkbox
          :model-value="allVisibleMembersSelected"
          :indeterminate="someVisibleMembersSelected"
          :disabled="loading || saving || !visibleMembers.length"
          @change="value => toggleSelectAllMembers(Boolean(value))"
        >
          {{ t("authorizationCenter.fieldSelect") }}
        </el-checkbox>
        <el-button
          v-operation="saveOperation"
          type="danger"
          plain
          size="small"
          :disabled="saving || loading || !roleId || !selectedToRemoveIds.length"
          @click="openBatchRemove"
        >
          {{ t("authorizationCenter.batchRemoveSelected", { count: selectedToRemoveIds.length }) }}
        </el-button>
      </template>
      <template #select="{ row }">
        <el-checkbox
          :model-value="selectedToRemoveIds.includes(row.id)"
          :disabled="saving || loading"
          :aria-label="row.name"
          @change="value => toggleRemoveRow(row.id, Boolean(value))"
        />
      </template>
      <template #operations="{ row }">
        <el-button link type="primary" :disabled="saving || loading" @click="emit('inspectSubject', row)">{{ t("authorizationCenter.inspectEffective") }}</el-button>
        <el-button v-operation="saveOperation" link type="danger" :disabled="saving || loading || !roleId" @click="openMembershipConfirm([row], false)">{{ t("authorizationCenter.removeFromRole") }}</el-button>
      </template>
      <template #pagination>
        <AppPagination v-model:current-page="memberPage" :page-size="20" :total="displayMembersTotal" :disabled="loading || saving" />
      </template>
    </ManagementTable>

    <ManagedDialog
      v-model="confirmVisible"
      :title="t('authorizationCenter.roleUsers')"
      width="min(540px, calc(100vw - 32px))"
      :close-on-click-modal="false"
      :busy="saving"
    >
      <el-alert :type="confirmAssign ? 'info' : 'warning'" :title="confirmMessage" :closable="false" show-icon class="confirm-alert" />
      <el-form label-position="top" class="business-border-label-form" @submit.prevent="submitMembershipChange">
        <el-form-item :label="t('authorizationCenter.reason')" required>
          <el-input v-model="confirmReason" :maxlength="500" clearable show-word-limit :disabled="saving" />
          <div class="reason-presets">
            <span class="reason-presets-label">{{ t("authorizationCenter.reasonPresetsLabel") }}</span>
            <el-button
              v-for="preset in REASON_PRESET_KEYS"
              :key="preset"
              size="small"
              plain
              :disabled="saving"
              @click="confirmReason = t('authorizationCenter.reasonPresets.' + preset)"
            >
              {{ t("authorizationCenter.reasonPresets." + preset) }}
            </el-button>
          </div>
        </el-form-item>
        <div class="confirm-actions">
          <el-button :disabled="saving" @click="confirmVisible = false">{{ t("organization.cancel") }}</el-button>
          <el-button
            :type="confirmAssign ? 'primary' : 'danger'"
            native-type="submit"
            :loading="saving"
            :disabled="!confirmReason.trim()"
          >
            {{ t(confirmAssign ? "authorizationCenter.addToRole" : "authorizationCenter.removeFromRole") }}
          </el-button>
        </div>
      </el-form>
    </ManagedDialog>
  </section>
</template>

<style scoped>
/* 沿用公共工作区和表格高度链，分页由 ManagementTable 固定在表体底部。 */
.role-users { display: flex; flex-direction: column; flex: 1; min-height: 0; min-width: 0; gap: var(--app-section-gap, 8px); }
.role-users-table { flex: 1 1 0; min-height: 220px; }
.role-members-table { border-top: 1px solid var(--el-border-color-lighter); padding-top: var(--app-content-padding, 8px); }
.role-users-context { padding: var(--app-content-padding, 8px); }
.role-users-search { display: flex; flex-wrap: wrap; gap: 8px; padding: var(--app-content-padding, 8px); background: var(--el-fill-color-lighter); }
.role-users-search .el-form-item { margin: 0; }
.role-users-search .management-filter-actions { margin-left: auto; }
.confirm-alert { margin-bottom: 12px; }
.reason-presets { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 6px; }
.reason-presets-label { font-size: 12px; color: var(--el-text-color-secondary); }
.confirm-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 12px; }
</style>
