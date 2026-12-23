<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { AppIcon } from "@appnexus/icons";
import {
  BusinessWorkspace,
  FloatingError,
  ManagedDialog,
  ManagementTable,
  TreeListTemplate,
  VxeColumn,
  VxeTable,
  setErrorFeedback,
  type ManagementColumn
} from "@appnexus/ui";
import StatusHistoryButton from "../StatusHistoryButton.vue";
import type {
  AccountingGroupApi,
  AccountingGroupDepartmentAssignment,
  AccountingGroupDepartmentLink,
  AccountingGroupOrganizationOption,
  AccountingGroupRecord
} from "./accountingGroup";

defineOptions({ inheritAttrs: false });

interface TreeNodeRow extends AccountingGroupRecord {
  children?: TreeNodeRow[];
}

const props = defineProps<{
  api: AccountingGroupApi;
  errorText: (error: unknown) => string;
}>();

const { t, locale } = useI18n();

const activeTab = ref<"tree" | "departments">("tree");
const loading = ref(false);
const saving = ref(false);
const error = ref("");
const dialogError = ref("");

const keyword = ref("");
const enabledFilter = ref<"ALL" | "ENABLED" | "DISABLED">("ALL");
const rows = ref<TreeNodeRow[]>([]);
const flatRecords = ref<AccountingGroupRecord[]>([]);
const orgOptions = ref<AccountingGroupOrganizationOption[]>([]);

// 表单弹出框状态（新建/编辑）
const editorOpen = ref(false);
const editorFormRef = ref<FormInstance>();
const editingId = ref("");
const editingVersion = ref(0);
const editorForm = reactive({
  parentId: "" as string,
  code: "",
  name: "",
  organizationId: "",
  remarks: ""
});

// 移动上级弹出框状态
const moveOpen = ref(false);
const movingGroup = ref<AccountingGroupRecord | null>(null);
const moveTargetParentId = ref<string>("");

// 左树右表适用部门页签状态
const treeCollapsed = ref(false);
const deptTreeNodes = ref<TreeNodeRow[]>([]);
const selectedGroup = ref<AccountingGroupRecord | null>(null);
const deptRows = ref<AccountingGroupDepartmentLink[]>([]);
const deptLoading = ref(false);

// 维护适用部门弹窗
const assignOpen = ref(false);
const allDepartments = ref<AccountingGroupOrganizationOption[]>([]);
const draftAssignments = ref<AccountingGroupDepartmentAssignment[]>([]);

const editorRules = computed<FormRules>(() => ({
  code: [
    { required: true, message: t("accountingGroup.editor.codeRequired"), trigger: "blur" },
    { pattern: /^[A-Za-z0-9._-]{1,64}$/, message: t("accountingGroup.editor.codePattern"), trigger: "blur" }
  ],
  name: [{ required: true, whitespace: true, message: t("accountingGroup.editor.nameRequired"), trigger: "blur" }],
  organizationId: [{ required: true, message: t("accountingGroup.editor.organizationRequired"), trigger: "change" }]
}));

const isCompactViewport = ref(false);
let mediaQuery: MediaQueryList | undefined;
const syncViewport = () => {
  isCompactViewport.value = mediaQuery ? mediaQuery.matches : false;
};

const groupColumns = computed<ManagementColumn[]>(() => [
  { key: "code", prop: "code", label: t("accountingGroup.table.codeName"), minWidth: 220 },
  { key: "path", prop: "path", label: t("accountingGroup.table.path"), minWidth: 200 },
  { key: "organizationName", prop: "organizationName", label: t("accountingGroup.table.organization"), minWidth: 150 },
  { key: "enabled", prop: "enabled", label: t("accountingGroup.table.status"), width: 96 },
  { key: "updatedAt", prop: "updatedAt", label: t("accountingGroup.table.updatedAt"), minWidth: 185 },
  {
    key: "operations",
    label: t("accountingGroup.table.actions"),
    ...(isCompactViewport.value ? { minWidth: 180 } : { width: 320, fixed: "right" as const })
  }
]);

const departmentColumns = computed<ManagementColumn[]>(() => [
  { key: "departmentCode", prop: "departmentCode", label: t("accountingGroup.departmentTab.departmentCode"), minWidth: 140 },
  { key: "departmentName", prop: "departmentName", label: t("accountingGroup.departmentTab.departmentName"), minWidth: 200 },
  { key: "departmentEnabled", prop: "departmentEnabled", label: t("accountingGroup.departmentTab.departmentStatus"), width: 110 },
  { key: "isDefault", prop: "isDefault", label: t("accountingGroup.departmentTab.departmentDefault"), width: 120 }
]);

const isSearchMode = computed(() => keyword.value.trim().length > 0 || enabledFilter.value !== "ALL");
const expandedRowKeys = computed(() => (isSearchMode.value ? flatRecords.value.map(item => item.id) : undefined));

function buildHierarchy(flat: AccountingGroupRecord[]): TreeNodeRow[] {
  const byId = new Map<string, TreeNodeRow>();
  flat.forEach(item => byId.set(item.id, { ...item, children: [] }));
  const roots: TreeNodeRow[] = [];
  byId.forEach(node => {
    if (node.parentId && byId.has(node.parentId)) {
      byId.get(node.parentId)!.children!.push(node);
    } else {
      roots.push(node);
    }
  });
  return roots;
}

function formatUpdatedAt(value?: string | null): string {
  if (!value) return "—";
  const date = new Date(value);
  const tag = locale.value === "zh" ? "zh-CN" : locale.value || undefined;
  return Number.isNaN(date.getTime())
    ? "—"
    : new Intl.DateTimeFormat(tag, { dateStyle: "medium", timeStyle: "medium" }).format(date);
}

async function loadTreeRoots() {
  loading.value = true;
  error.value = "";
  try {
    const enabledParam =
      enabledFilter.value === "ENABLED" ? true : enabledFilter.value === "DISABLED" ? false : undefined;
    const res = await props.api.list({
      keyword: keyword.value.trim() || undefined,
      enabled: enabledParam,
      page: 1,
      size: 200
    });
    flatRecords.value = res.rows;
    rows.value = buildHierarchy(res.rows);
  } catch (err) {
    await setErrorFeedback(error, props.errorText(err));
  } finally {
    loading.value = false;
  }
}

async function loadAllForSideTree() {
  try {
    const res = await props.api.list({ page: 1, size: 200 });
    deptTreeNodes.value = buildHierarchy(res.rows);
    if (!selectedGroup.value && res.rows.length > 0) {
      await selectGroupNode(res.rows[0]);
    } else if (selectedGroup.value) {
      const refreshed = res.rows.find(item => item.id === selectedGroup.value!.id);
      if (refreshed) {
        await selectGroupNode(refreshed);
      } else {
        selectedGroup.value = null;
        deptRows.value = [];
      }
    }
  } catch (err) {
    await setErrorFeedback(error, props.errorText(err));
  }
}

async function selectGroupNode(node: AccountingGroupRecord) {
  selectedGroup.value = node;
  deptLoading.value = true;
  try {
    deptRows.value = await props.api.listDepartments(node.id);
  } catch (err) {
    await setErrorFeedback(error, props.errorText(err));
    deptRows.value = [];
  } finally {
    deptLoading.value = false;
  }
}

async function loadOrgOptions(action: "read" | "create" | "update") {
  try {
    orgOptions.value = await props.api.organizationOptions(action);
  } catch (err) {
    orgOptions.value = [];
    await setErrorFeedback(dialogError, props.errorText(err));
  }
}

async function openCreate(parent?: AccountingGroupRecord) {
  dialogError.value = "";
  editingId.value = "";
  editingVersion.value = 0;
  editorForm.parentId = parent ? parent.id : "";
  editorForm.code = "";
  editorForm.name = "";
  editorForm.organizationId = parent ? parent.organizationId : "";
  editorForm.remarks = "";
  editorOpen.value = true;
  await loadOrgOptions("create");
}

async function openEdit(row: AccountingGroupRecord) {
  dialogError.value = "";
  editingId.value = row.id;
  editingVersion.value = row.version;
  editorForm.parentId = row.parentId ?? "";
  editorForm.code = row.code;
  editorForm.name = row.name;
  editorForm.organizationId = row.organizationId;
  editorForm.remarks = row.remarks ?? "";
  editorOpen.value = true;
  await loadOrgOptions("update");
}

async function submitEditor() {
  dialogError.value = "";
  const valid = await editorFormRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    if (!editingId.value) {
      await props.api.create({
        parentId: editorForm.parentId || null,
        code: editorForm.code.trim(),
        name: editorForm.name.trim(),
        organizationId: editorForm.organizationId,
        remarks: editorForm.remarks.trim()
      });
      ElMessage.success(t("accountingGroup.messages.created"));
    } else {
      await props.api.update(editingId.value, {
        parentId: editorForm.parentId || null,
        name: editorForm.name.trim(),
        organizationId: editorForm.organizationId,
        remarks: editorForm.remarks.trim(),
        version: editingVersion.value
      });
      ElMessage.success(t("accountingGroup.messages.saved"));
    }
    editorOpen.value = false;
    await refreshCurrentView();
  } catch (err) {
    await setErrorFeedback(dialogError, props.errorText(err));
  } finally {
    saving.value = false;
  }
}

function collectSubtreeIds(rootId: string, list: AccountingGroupRecord[]): Set<string> {
  const excluded = new Set<string>([rootId]);
  let changed = true;
  while (changed) {
    changed = false;
    list.forEach(item => {
      if (item.parentId && excluded.has(item.parentId) && !excluded.has(item.id)) {
        excluded.add(item.id);
        changed = true;
      }
    });
  }
  return excluded;
}

const moveCandidateNodes = computed(() => {
  if (!movingGroup.value) return [];
  const excluded = collectSubtreeIds(movingGroup.value.id, flatRecords.value);
  return flatRecords.value.filter(item => !excluded.has(item.id));
});

async function openMove(row: AccountingGroupRecord) {
  dialogError.value = "";
  movingGroup.value = row;
  moveTargetParentId.value = row.parentId ?? "";
  moveOpen.value = true;
  try {
    const full = await props.api.list({ page: 1, size: 200 });
    flatRecords.value = full.rows;
  } catch (err) {
    await setErrorFeedback(dialogError, props.errorText(err));
  }
}

async function confirmMove() {
  if (!movingGroup.value) return;
  saving.value = true;
  dialogError.value = "";
  try {
    await props.api.move(movingGroup.value.id, {
      parentId: moveTargetParentId.value || null,
      version: movingGroup.value.version
    });
    ElMessage.success(t("accountingGroup.messages.moved"));
    moveOpen.value = false;
    await refreshCurrentView();
  } catch (err) {
    await setErrorFeedback(dialogError, props.errorText(err));
  } finally {
    saving.value = false;
  }
}

async function toggleStatus(row: AccountingGroupRecord) {
  const targetEnabled = !row.enabled;
  const confirmed = await ElMessageBox.confirm(
    t(targetEnabled ? "accountingGroup.messages.confirmEnable" : "accountingGroup.messages.confirmDisable", {
      name: row.name
    }),
    t("accountingGroup.messages.confirmTitle"),
    {
      type: "warning",
      confirmButtonText: t(targetEnabled ? "accountingGroup.actions.enable" : "accountingGroup.actions.disable"),
      cancelButtonText: t("accountingGroup.actions.cancel")
    }
  ).then(() => true, () => false);
  if (!confirmed) return;
  error.value = "";
  try {
    await props.api.setStatus(row.id, { enabled: targetEnabled, version: row.version });
    ElMessage.success(t(targetEnabled ? "accountingGroup.messages.enabledSuccess" : "accountingGroup.messages.disabledSuccess"));
    await refreshCurrentView();
  } catch (err) {
    await setErrorFeedback(error, props.errorText(err));
  }
}

async function openAssignDepartments() {
  if (!selectedGroup.value) return;
  dialogError.value = "";
  draftAssignments.value = deptRows.value.map(item => ({
    departmentId: item.departmentId,
    isDefault: item.isDefault
  }));
  assignOpen.value = true;
  try {
    allDepartments.value = await props.api.organizationOptions("read");
  } catch (err) {
    allDepartments.value = [];
    await setErrorFeedback(dialogError, props.errorText(err));
  }
}

function isAssigned(deptId: string): boolean {
  return draftAssignments.value.some(item => item.departmentId === deptId);
}

function isDefaultDept(deptId: string): boolean {
  return draftAssignments.value.find(item => item.departmentId === deptId)?.isDefault ?? false;
}

function toggleDepartment(deptId: string, checked: boolean) {
  if (checked) {
    if (!isAssigned(deptId)) {
      draftAssignments.value.push({ departmentId: deptId, isDefault: false });
    }
  } else {
    draftAssignments.value = draftAssignments.value.filter(item => item.departmentId !== deptId);
  }
}

function toggleDefault(deptId: string, isDefault: boolean) {
  let found = draftAssignments.value.find(item => item.departmentId === deptId);
  if (!found && isDefault) {
    found = { departmentId: deptId, isDefault: true };
    draftAssignments.value.push(found);
  } else if (found) {
    found.isDefault = isDefault;
  }
}

async function saveDepartments() {
  if (!selectedGroup.value) return;
  saving.value = true;
  dialogError.value = "";
  try {
    const updated = await props.api.assignDepartments(selectedGroup.value.id, {
      departments: draftAssignments.value,
      version: selectedGroup.value.version
    });
    selectedGroup.value = updated;
    deptRows.value = updated.departments;
    assignOpen.value = false;
    ElMessage.success(t("accountingGroup.messages.departmentsSaved"));
    await loadAllForSideTree();
  } catch (err) {
    await setErrorFeedback(dialogError, props.errorText(err));
  } finally {
    saving.value = false;
  }
}

function resetSearch() {
  keyword.value = "";
  enabledFilter.value = "ALL";
  void loadTreeRoots();
}

async function refreshCurrentView() {
  await loadTreeRoots();
  if (activeTab.value === "departments") {
    await loadAllForSideTree();
  }
}

watch(activeTab, tab => {
  if (tab === "departments") {
    void loadAllForSideTree();
  } else {
    void loadTreeRoots();
  }
});

onMounted(() => {
  if (typeof window !== "undefined" && typeof window.matchMedia === "function") {
    mediaQuery = window.matchMedia("(max-width: 760px)");
    syncViewport();
    mediaQuery.addEventListener("change", syncViewport);
  }
  void loadTreeRoots();
});

onBeforeUnmount(() => {
  mediaQuery?.removeEventListener("change", syncViewport);
});
</script>

<template>
  <BusinessWorkspace
    v-bind="$attrs"
    :title="t('accountingGroup.title')"
    :description="t('accountingGroup.description')"
  >
    <template #navigation>
      <el-tabs v-model="activeTab" class="management-tabs">
        <el-tab-pane :label="t('accountingGroup.tabs.tree')" name="tree" />
        <el-tab-pane :label="t('accountingGroup.tabs.departments')" name="departments" />
      </el-tabs>
    </template>

    <template v-if="activeTab === 'tree'" #search>
      <el-form inline @submit.prevent="loadTreeRoots">
        <el-form-item :label="t('accountingGroup.search.keyword')">
          <el-input v-model="keyword" :placeholder="t('accountingGroup.search.keywordPlaceholder')" clearable />
        </el-form-item>
        <el-form-item :label="t('accountingGroup.search.status')">
          <el-select v-model="enabledFilter" style="width: 140px">
            <el-option :label="t('accountingGroup.search.allStatus')" value="ALL" />
            <el-option :label="t('accountingGroup.search.enabled')" value="ENABLED" />
            <el-option :label="t('accountingGroup.search.disabled')" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item class="management-filter-actions">
          <el-button v-operation="'AccountingGroup.list'" type="primary" native-type="submit" :loading="loading">
            {{ t("accountingGroup.search.query") }}
          </el-button>
          <el-button v-operation="'AccountingGroup.list'" :disabled="loading" @click="resetSearch">
            {{ t("accountingGroup.search.reset") }}
          </el-button>
        </el-form-item>
      </el-form>
    </template>

    <template #feedback>
      <FloatingError :title="error" scope="accountingGroupError" />
    </template>

    <template #data>
      <ManagementTable
        v-if="activeTab === 'tree'"
        embedded
        heading-level="h2"
        :title="t('accountingGroup.table.title')"
        :rows="rows"
        :columns="groupColumns"
        :loading="loading"
        :busy="saving"
        :excel-export="false"
        :paginate-locally="false"
        row-key="id"
        :expanded-row-keys="expandedRowKeys"
        :empty-text="t('accountingGroup.table.empty')"
        @refresh="loadTreeRoots"
      >
        <template #actions>
          <el-button v-operation="'AccountingGroup.create'" type="primary" @click="openCreate()">
            <AppIcon name="add" /> {{ t("accountingGroup.actions.create") }}
          </el-button>
        </template>
        <template #code="{ row }">
          <span class="ag-code">{{ row.code }}</span>
          <span class="ag-name">{{ row.name }}</span>
          <el-tag v-if="row.parentId && !row.parentVisible" size="small" type="warning" class="ml-1">
            {{ t("accountingGroup.table.parentInvisible") }}
          </el-tag>
        </template>
        <template #organizationName="{ row }">
          {{ row.organizationName || row.organizationId }}
        </template>
        <template #enabled="{ row }">
          <el-tag class="app-status-tag" :type="row.enabled ? 'success' : 'info'">
            {{ t(row.enabled ? "accountingGroup.search.enabled" : "accountingGroup.search.disabled") }}
          </el-tag>
        </template>
        <template #updatedAt="{ row }">
          {{ formatUpdatedAt((row as AccountingGroupRecord & { audit?: { updatedAt?: string } }).audit?.updatedAt) }}
        </template>
        <template #operations="{ row }">
          <el-button
            v-operation="'AccountingGroup.create'"
            link
            type="primary"
            :disabled="!row.enabled || row.depth >= 6"
            @click="openCreate(row as AccountingGroupRecord)"
          >
            {{ t("accountingGroup.actions.createChild") }}
          </el-button>
          <el-button
            v-operation="'AccountingGroup.update'"
            link
            type="primary"
            @click="openEdit(row as AccountingGroupRecord)"
          >
            {{ t("accountingGroup.actions.edit") }}
          </el-button>
          <el-button
            v-operation="'AccountingGroup.move'"
            link
            type="primary"
            @click="openMove(row as AccountingGroupRecord)"
          >
            {{ t("accountingGroup.actions.move") }}
          </el-button>
          <el-button
            v-operation="'AccountingGroup.setStatus'"
            link
            :type="row.enabled ? 'danger' : 'primary'"
            @click="toggleStatus(row as AccountingGroupRecord)"
          >
            {{ t(row.enabled ? "accountingGroup.actions.disable" : "accountingGroup.actions.enable") }}
          </el-button>
          <StatusHistoryButton
            operation="AccountingGroup.readStatusHistory"
            :load="(page, size) => api.readStatusHistory(row.id, page, size)"
            :error-text="errorText"
          />
        </template>
      </ManagementTable>

      <TreeListTemplate
        v-else
        embedded
        :tree-label="t('accountingGroup.departmentTab.treeTitle')"
        v-model:collapsed="treeCollapsed"
      >
        <template #treeHeader><strong>{{ t("accountingGroup.departmentTab.treeTitle") }}</strong></template>
        <template #tree>
          <el-tree
            :data="deptTreeNodes"
            node-key="id"
            default-expand-all
            highlight-current
            :props="{ label: 'name', children: 'children' }"
            @node-click="(node: TreeNodeRow) => selectGroupNode(node)"
          >
            <template #default="{ data }">
              <span class="ag-tree-label" :title="`${data.code} ${data.name}`">
                {{ data.code }} {{ data.name }}
              </span>
            </template>
          </el-tree>
        </template>

        <template #header>
          <div class="ag-dept-toolbar">
            <span v-if="selectedGroup">
              {{ t("accountingGroup.departmentTab.currentGroup") }}<strong>{{ selectedGroup.code }} {{ selectedGroup.name }}</strong>
            </span>
            <span v-else>{{ t("accountingGroup.departmentTab.selectGroupHint") }}</span>
            <el-button
              v-operation="'AccountingGroup.assignDepartments'"
              type="primary"
              :disabled="!selectedGroup"
              @click="openAssignDepartments"
            >
              {{ t("accountingGroup.actions.maintainDepartments") }}
            </el-button>
          </div>
        </template>

        <template #table>
          <ManagementTable
            embedded
            heading-level="h2"
            :title="t('accountingGroup.departmentTab.tableTitle')"
            :rows="deptRows"
            :columns="departmentColumns"
            :loading="deptLoading"
            :excel-export="false"
            :empty-text="t('accountingGroup.departmentTab.empty')"
          >
            <template #departmentEnabled="{ row }">
              <el-tag class="app-status-tag" :type="row.departmentEnabled ? 'success' : 'info'">
                {{ t(row.departmentEnabled ? "accountingGroup.search.enabled" : "accountingGroup.search.disabled") }}
              </el-tag>
            </template>
            <template #isDefault="{ row }">
              <el-tag v-if="row.isDefault" class="app-status-tag" type="success">{{ t("accountingGroup.departmentTab.defaultTag") }}</el-tag>
              <span v-else>{{ t("accountingGroup.departmentTab.notDefault") }}</span>
            </template>
          </ManagementTable>
        </template>
      </TreeListTemplate>

      <ManagedDialog
        v-model="editorOpen"
        :title="t(editingId ? 'accountingGroup.editor.editTitle' : 'accountingGroup.editor.createTitle')"
        :busy="saving"
        width="min(560px, calc(100vw - 32px))"
      >
        <FloatingError :title="dialogError" scope="accountingGroupEditorError" />
        <el-form
          ref="editorFormRef"
          class="business-border-label-form"
          :model="editorForm"
          :rules="editorRules"
          label-position="top"
          @submit.prevent="submitEditor"
        >
          <el-form-item :label="t('accountingGroup.editor.code')" prop="code">
            <el-input v-model="editorForm.code" :disabled="Boolean(editingId)" maxlength="64" />
          </el-form-item>
          <el-form-item :label="t('accountingGroup.editor.name')" prop="name">
            <el-input v-model="editorForm.name" maxlength="200" />
          </el-form-item>
          <el-form-item :label="t('accountingGroup.editor.organization')" prop="organizationId">
            <el-select v-model="editorForm.organizationId" filterable :placeholder="t('accountingGroup.editor.organizationPlaceholder')" class="w-full">
              <el-option
                v-for="org in orgOptions"
                :key="org.id"
                :label="`${org.code} ${org.name}`"
                :value="org.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('accountingGroup.editor.remarks')">
            <el-input v-model="editorForm.remarks" type="textarea" :rows="3" maxlength="500" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button
            v-if="!editingId"
            v-operation="'AccountingGroup.create'"
            :disabled="saving"
            @click="editorOpen = false"
          >
            {{ t("accountingGroup.actions.cancel") }}
          </el-button>
          <el-button
            v-else
            v-operation="'AccountingGroup.update'"
            :disabled="saving"
            @click="editorOpen = false"
          >
            {{ t("accountingGroup.actions.cancel") }}
          </el-button>
          <el-button
            v-if="!editingId"
            v-operation="'AccountingGroup.create'"
            type="primary"
            :loading="saving"
            @click="submitEditor"
          >
            {{ t("accountingGroup.actions.save") }}
          </el-button>
          <el-button
            v-else
            v-operation="'AccountingGroup.update'"
            type="primary"
            :loading="saving"
            @click="submitEditor"
          >
            {{ t("accountingGroup.actions.save") }}
          </el-button>
        </template>
      </ManagedDialog>

      <ManagedDialog
        v-model="moveOpen"
        :title="t('accountingGroup.moveDialog.title')"
        :busy="saving"
        width="min(480px, calc(100vw - 32px))"
      >
        <FloatingError :title="dialogError" scope="accountingGroupMoveError" />
        <el-form class="business-border-label-form" label-position="top">
          <el-form-item :label="t('accountingGroup.moveDialog.targetParent')">
            <el-select v-model="moveTargetParentId" clearable filterable :placeholder="t('accountingGroup.moveDialog.targetParentPlaceholder')" class="w-full">
              <el-option
                v-for="cand in moveCandidateNodes"
                :key="cand.id"
                :label="`${cand.code} ${cand.path || cand.name}`"
                :value="cand.id"
              />
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button v-operation="'AccountingGroup.move'" :disabled="saving" @click="moveOpen = false">{{ t("accountingGroup.actions.cancel") }}</el-button>
          <el-button v-operation="'AccountingGroup.move'" type="primary" :loading="saving" @click="confirmMove">
            {{ t("accountingGroup.actions.confirmMove") }}
          </el-button>
        </template>
      </ManagedDialog>

      <ManagedDialog
        v-model="assignOpen"
        :title="t('accountingGroup.assignDialog.title')"
        :busy="saving"
        width="min(640px, calc(100vw - 32px))"
      >
        <FloatingError :title="dialogError" scope="accountingGroupAssignError" />
        <VxeTable :data="allDepartments" border="inner" size="small" max-height="380">
          <VxeColumn :title="t('accountingGroup.assignDialog.applicable')" width="76" align="center">
            <template #default="{ row }">
              <el-checkbox
                v-operation="'AccountingGroup.assignDepartments'"
                :model-value="isAssigned(row.id)"
                @change="(checked: boolean) => toggleDepartment(row.id, Boolean(checked))"
              />
            </template>
          </VxeColumn>
          <VxeColumn field="code" :title="t('accountingGroup.departmentTab.departmentCode')" min-width="140" />
          <VxeColumn field="name" :title="t('accountingGroup.departmentTab.departmentName')" min-width="200" />
          <VxeColumn :title="t('accountingGroup.assignDialog.setDefault')" width="110" align="center">
            <template #default="{ row }">
              <el-checkbox
                v-operation="'AccountingGroup.assignDepartments'"
                :model-value="isDefaultDept(row.id)"
                :disabled="!isAssigned(row.id)"
                @click.stop
                @change="(val: boolean) => toggleDefault(row.id, Boolean(val))"
              >
                {{ t("accountingGroup.assignDialog.defaultCheckbox") }}
              </el-checkbox>
            </template>
          </VxeColumn>
        </VxeTable>
        <template #footer>
          <el-button v-operation="'AccountingGroup.assignDepartments'" :disabled="saving" @click="assignOpen = false">
            {{ t("accountingGroup.actions.cancel") }}
          </el-button>
          <el-button
            v-operation="'AccountingGroup.assignDepartments'"
            type="primary"
            :loading="saving"
            @click="saveDepartments"
          >
            {{ t("accountingGroup.actions.saveDepartments") }}
          </el-button>
        </template>
      </ManagedDialog>
    </template>
  </BusinessWorkspace>
</template>

<style scoped>
.ag-code {
  font-family: var(--el-font-family);
  font-weight: 600;
  margin-right: 6px;
}
.ag-dept-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  width: 100%;
  gap: 12px;
}
.ag-tree-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}
</style>
