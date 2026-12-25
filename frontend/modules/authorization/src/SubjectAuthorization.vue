<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { AppPagination, FloatingError, InfoHint, localizedText, ManagementTable, setErrorFeedback, type ManagementColumn } from "@appnexus/ui";
import { AppIcon } from "@appnexus/icons";
import { countDiagnosticStatuses, filterDiagnostics, type DiagnosticStatusFilter } from "./authorizationUx";
import type { AuthorizationSubject, EffectivePermission, OperationDiagnosis, RoleItem, RoleManagementApi, SubjectAuthorizationApi } from "./index";

/** 只读展示当前用户的角色列表及权限解释，关系以服务端授权快照为准。支持指定初始主体直达诊断。 */
const props = defineProps<{
  api: SubjectAuthorizationApi;
  roleApi: RoleManagementApi;
  initialSubject?: AuthorizationSubject | null;
  errorText: (error: unknown) => string;
}>();
const { t, te, locale } = useI18n();
const rows = ref<AuthorizationSubject[]>([]);
const total = ref(0);
const page = ref(1);
const query = ref("");
const submittedQuery = ref("");
const roles = ref<RoleItem[]>([]);
const subject = ref<AuthorizationSubject>();
const assignedRoleIds = ref<string[]>([]);
/** 仅折叠角色列表，保留当前用户选择。 */
const roleExpanded = ref(true);
const detailTab = ref("diagnostics");
const diagnostics = ref<OperationDiagnosis[]>([]);
const diagnosticQuery = ref("");
const diagnosticStatus = ref<DiagnosticStatusFilter>("ALL");
const effectiveQuery = ref("");
const effectiveFilter = ref<"ALL" | "EFFECTIVE" | "INACTIVE">("ALL");

const diagnosticCounts = computed(() => countDiagnosticStatuses(diagnostics.value));
const diagnosticRows = computed(() => filterDiagnostics(diagnostics.value, diagnosticQuery.value, diagnosticStatus.value));

const effective = ref<EffectivePermission[]>([]);
const effectiveCounts = computed(() => {
  let active = 0;
  for (const item of effective.value) if (item.effective) active += 1;
  return { ALL: effective.value.length, EFFECTIVE: active, INACTIVE: effective.value.length - active };
});
const effectiveRows = computed(() => {
  const keyword = effectiveQuery.value.trim().toLowerCase();
  return effective.value.filter(item => {
    if (effectiveFilter.value === "EFFECTIVE" && !item.effective) return false;
    if (effectiveFilter.value === "INACTIVE" && item.effective) return false;
    if (!keyword) return true;
    return item.permissionCode.toLowerCase().includes(keyword) || item.sources.some(s => s.roleName.toLowerCase().includes(keyword));
  });
});

const loading = ref(false);
const detailLoading = ref(false);
const ready = ref(false);
const error = ref("");
const detailError = ref("");
let listRequest = 0;
let detailRequest = 0;

const columns = computed<ManagementColumn[]>(() => [
  { key: "name", prop: "name", label: t("authorizationCenter.subject"), minWidth: 160 },
  { key: "detail", prop: "detail", label: t("authorizationCenter.account"), minWidth: 140 },
  { key: "operations", label: t("tenant.operation"), width: 120 }
]);
/** 仅显示快照已分配角色；目录缺失时保留原标识，避免静默遗漏历史关系。 */
const assignedRoles = computed(() =>
  assignedRoleIds.value.map(id => roles.value.find(role => role.id === id) ?? { id, name: t("authorizationCenter.unavailableRole"), code: id, status: "" })
);
const roleColumns = computed<ManagementColumn[]>(() => [
  { key: "status", label: t("roleManagement.status"), width: 100 },
  { key: "code", prop: "code", label: t("roleManagement.code"), minWidth: 180 },
  { key: "name", prop: "name", label: t("roleManagement.name"), minWidth: 150 }
]);

function diagnosticTagType(status: OperationDiagnosis["status"]): "success" | "warning" | "danger" {
  if (status === "FUNCTION_GRANTED") return "success";
  if (status === "OBJECT_CHECK_REQUIRED") return "warning";
  return "danger";
}

function fieldModeLabel(mode: string): string {
  const key = "authorizationCenter.fieldModes." + mode;
  return te(key) ? t(key) : mode;
}

function scopeLabel(scope: string): string {
  if (scope === "NOT_APPLICABLE") return t("operationDiagnostics.notApplicable");
  const key = "authorizationCenter.scopes." + scope;
  return te(key) ? t(key) : scope;
}

/** 后到目录响应不得覆盖新查询；首次成功读取非空目录时默认选择首位用户。 */
async function loadList() {
  const request = ++listRequest;
  loading.value = true;
  error.value = "";
  try {
    const result = await props.api.subjects(page.value, submittedQuery.value);
    if (request !== listRequest) return;
    rows.value = result.items;
    total.value = result.total;
    if (!subject.value) {
      if (props.initialSubject) await open(props.initialSubject);
      else if (result.items.length) await open(result.items[0]);
    }
  } catch (cause) {
    if (request === listRequest) await setErrorFeedback(error, props.errorText(cause));
  } finally {
    if (request === listRequest) loading.value = false;
  }
}

/** 读取全部角色页，避免超过 100 条后已分配角色无法匹配名称。 */
async function loadRoles() {
  const items: RoleItem[] = [];
  for (let current = 1; ; current++) {
    const result = await props.roleApi.list({ query: "", page: current, pageSize: 100 });
    items.push(...result.items);
    if (items.length >= result.total) return items;
    if (!result.items.length) throw new Error(t("authorizationCenter.roleListChanged"));
  }
}

/** 切换用户后重新读取角色和解释；旧请求由详情序号隔离。 */
async function open(row: AuthorizationSubject) {
  subject.value = row;
  await loadDetail();
}

/** 读取同一用户的快照及解释，失败时不展示上一用户角色。 */
async function loadDetail() {
  if (!subject.value) return;
  const id = subject.value.id;
  const request = ++detailRequest;
  detailLoading.value = true;
  ready.value = false;
  detailError.value = "";
  assignedRoleIds.value = [];
  roles.value = [];
  effective.value = [];
  diagnostics.value = [];
  try {
    const [assignment, explanations, catalog, operationDetails] = await Promise.all([
      props.api.assignment(id),
      props.api.effective(id),
      loadRoles(),
      props.api.diagnostics(id)
    ]);
    if (request !== detailRequest) return;
    assignedRoleIds.value = [...assignment.roleIds];
    roles.value = catalog;
    effective.value = explanations;
    diagnostics.value = operationDetails;
    ready.value = true;
  } catch (cause) {
    if (request === detailRequest) await setErrorFeedback(detailError, props.errorText(cause));
  } finally {
    if (request === detailRequest) detailLoading.value = false;
  }
}

function search(reset = false) {
  if (reset) query.value = "";
  submittedQuery.value = query.value.trim();
  page.value = 1;
  void loadList();
}

function inactiveReason(value: string | null) {
  const key = "authorizationCenter.reasons." + value;
  return value && te(key) ? t(key) : t("authorizationCenter.unknownReason");
}

onMounted(loadList);
onBeforeUnmount(() => {
  ++listRequest;
  ++detailRequest;
});
/** 只读列表无待保存草稿，供外层弹框统一检查关闭。 */
defineExpose({ canLeave: async () => true });
</script>

<template>
  <div class="subject-workspace">
    <section class="subject-directory">
      <el-form class="subject-search query-border-label-form" inline @submit.prevent="search()">
        <el-form-item :label="t('authorizationCenter.subjectQuery')"><el-input v-model="query" clearable :maxlength="100" /></el-form-item>
        <el-form-item>
          <el-button type="primary" native-type="submit" :disabled="loading">{{ t("authorizationCenter.search") }}</el-button>
          <el-button :disabled="loading" @click="search(true)">{{ t("authorizationCenter.reset") }}</el-button>
        </el-form-item>
      </el-form>
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" show-icon>
        <el-button link @click="loadList">{{ t("account.retry") }}</el-button>
      </FloatingError>
      <ManagementTable :title="t('authorizationCenter.subjects')" fit-height :rows="rows" :columns="columns" :loading="loading" :total="total" row-key="id" :current-row-key="subject?.id" embedded @refresh="loadList">
        <template #operations="{ row }">
          <el-button link type="primary" :disabled="detailLoading" @click="open(row)">{{ t("authorizationCenter.viewRoles") }}</el-button>
        </template>
        <template #pagination>
          <AppPagination v-model:current-page="page" :page-size="20" :total="total" layout="prev, pager, next" :disabled="loading" @current-change="loadList" />
        </template>
      </ManagementTable>
    </section>

    <section v-loading="detailLoading" class="subject-editor">
      <el-empty v-if="!subject" :description="t('authorizationCenter.selectSubject')" />
      <template v-else>
        <section class="subject-role-panel">
          <div class="subject-role-heading">
            <h2>{{ subject.name }}</h2>
            <el-button
              text
              :aria-label="t(roleExpanded ? 'authorizationCenter.collapseRoles' : 'authorizationCenter.expandRoles')"
              :aria-expanded="roleExpanded"
              aria-controls="subject-role-form"
              @click="roleExpanded = !roleExpanded"
            >
              <AppIcon :name="roleExpanded ? 'arrowUp' : 'arrowDown'" :size="18" />
            </el-button>
          </div>
          <div id="subject-role-form" v-show="roleExpanded">
            <el-alert v-if="subject.enabled === false" type="warning" :title="t('authorizationCenter.subjectDisabled')" :closable="false" />
            <FloatingError v-if="detailError" type="error" :title="detailError" scope="detailError" :closable="false" show-icon>
              <el-button link @click="loadDetail">{{ t("authorizationCenter.reload") }}</el-button>
            </FloatingError>
            <ManagementTable :title="t('authorizationCenter.subjectRoles')" heading-level="h2" :rows="assignedRoles" :columns="roleColumns" :loading="detailLoading" :total="assignedRoles.length" embedded @refresh="loadDetail">
              <template #status="{ row }">
                <el-tag class="app-status-tag" v-if="row.status" :type="row.status === 'ENABLED' ? 'success' : 'info'">{{ t("roleManagement.statuses." + row.status) }}</el-tag>
                <span v-else>—</span>
              </template>
            </ManagementTable>
          </div>
        </section>

        <section class="subject-analysis">
          <el-tabs v-model="detailTab">
            <el-tab-pane :label="t('operationDiagnostics.title')" name="diagnostics" />
            <el-tab-pane :label="t('authorizationCenter.effectivePermissions')" name="effective" />
          </el-tabs>

          <div v-show="detailTab === 'diagnostics'" class="subject-analysis-scroll">
            <div class="analysis-toolbar">
              <div class="analysis-heading">
                <h2>{{ t("operationDiagnostics.title") }}<InfoHint :content="t('operationDiagnostics.limits')" /></h2>
              </div>
              <el-radio-group v-model="diagnosticStatus" size="small" class="status-filter-group">
                <el-radio-button value="ALL">{{ t("operationDiagnostics.filterAll", { count: diagnosticCounts.ALL }) }}</el-radio-button>
                <el-radio-button value="FUNCTION_GRANTED">{{ t("operationDiagnostics.filterGranted", { count: diagnosticCounts.FUNCTION_GRANTED }) }}</el-radio-button>
                <el-radio-button value="OBJECT_CHECK_REQUIRED">{{ t("operationDiagnostics.filterObjectCheck", { count: diagnosticCounts.OBJECT_CHECK_REQUIRED }) }}</el-radio-button>
                <el-radio-button value="NOT_GRANTED">{{ t("operationDiagnostics.filterDenied", { count: diagnosticCounts.NOT_GRANTED }) }}</el-radio-button>
              </el-radio-group>
              <el-input v-model="diagnosticQuery" clearable :placeholder="t('operationDiagnostics.search')" />
            </div>

            <el-empty v-if="ready && !diagnosticRows.length" :image-size="48" :description="t('management.noResults')" />
            <el-collapse v-else>
              <el-collapse-item v-for="item in diagnosticRows" :key="item.operation.id" :name="item.operation.id">
                <template #title>
                  <div class="diag-title">
                    <el-tag size="small" :type="diagnosticTagType(item.status)" effect="light">
                      {{ t("operationDiagnostics." + item.status) }}
                    </el-tag>
                    <strong class="diag-name">{{ localizedText(locale, item.operation.nameZh, item.operation.nameEn) }}</strong>
                    <span class="diag-id">{{ item.operation.id }}</span>
                  </div>
                </template>
                <div class="diag-detail">
                  <div v-if="item.pages.length" class="diag-block">
                    <div class="diag-block-label">{{ t("operationDiagnostics.pageAccessSection") }}</div>
                    <div v-for="p in item.pages" :key="p.page" class="diag-row">
                      <code class="diag-code">{{ p.path }}</code>
                      <el-tag size="small" :type="p.accessible ? 'success' : 'danger'" effect="plain">
                        {{ t(p.accessible ? "operationDiagnostics.pageAllowed" : "operationDiagnostics.pageDenied") }}
                      </el-tag>
                      <el-tag size="small" :type="p.visible ? 'info' : 'warning'" effect="plain">
                        {{ t(p.visible ? "operationDiagnostics.menuVisible" : "operationDiagnostics.menuHidden") }}
                      </el-tag>
                      <span v-for="reason in p.reasons" :key="reason" class="diag-reason">· {{ t("operationDiagnostics.reasons." + reason) }}</span>
                    </div>
                  </div>

                  <div v-if="item.data.length" class="diag-block">
                    <div class="diag-block-label">{{ t("operationDiagnostics.dataScopeSection") }}</div>
                    <div v-for="data in item.data" :key="data.permission" class="diag-row">
                      <code class="diag-code">{{ data.permission }}</code>
                      <el-tag size="small" type="info" effect="plain">{{ scopeLabel(data.scope) }}</el-tag>
                      <span v-if="data.organizations.length" class="diag-meta">{{ t("authorizationCenter.organizationCount", { count: data.organizations.length }) }}</span>
                      <el-tag v-for="(mode, field) in data.fields" :key="field" size="small" type="warning" effect="plain">
                        {{ field }}：{{ fieldModeLabel(mode) }}
                      </el-tag>
                    </div>
                  </div>

                  <div v-if="item.permissions.length" class="diag-block">
                    <div class="diag-block-label">{{ t("operationDiagnostics.permissionSourceSection") }}</div>
                    <div v-for="permission in item.permissions" :key="permission.permissionCode" class="diag-row">
                      <code class="diag-code">{{ permission.permissionCode }}</code>
                      <el-tag size="small" :type="permission.effective ? 'success' : 'danger'" effect="plain">
                        {{ permission.effective ? t("authorizationCenter.effective") : t("operationDiagnostics.missing") }}
                      </el-tag>
                      <span v-for="source in permission.sources" :key="source.roleId" class="diag-meta">
                        · {{ source.roleName }}（{{ source.effective ? t("authorizationCenter.effective") : inactiveReason(source.inactiveReason) }}{{ source.scopeSource ? " / " + t("authorizationCenter.scopeSources." + source.scopeSource) : "" }}）
                      </span>
                    </div>
                  </div>

                  <div class="diag-footnote">
                    <span>{{ t("operationDiagnostics.objectHint") }}</span>
                    <span class="diag-policy">{{ t("operationDiagnostics.policyLabel") }}：{{ item.operation.policy }}</span>
                  </div>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>

          <div v-show="detailTab === 'effective'" class="subject-analysis-scroll">
            <div class="analysis-toolbar">
              <div class="analysis-heading">
                <h2 class="explanation-heading">{{ t("authorizationCenter.effectivePermissions") }}<InfoHint :content="t('authorizationCenter.explanationNote')" /></h2>
              </div>
              <el-radio-group v-model="effectiveFilter" size="small" class="status-filter-group">
                <el-radio-button value="ALL">{{ t("operationDiagnostics.effectiveAll", { count: effectiveCounts.ALL }) }}</el-radio-button>
                <el-radio-button value="EFFECTIVE">{{ t("operationDiagnostics.effectiveActive", { count: effectiveCounts.EFFECTIVE }) }}</el-radio-button>
                <el-radio-button value="INACTIVE">{{ t("operationDiagnostics.effectiveInactive", { count: effectiveCounts.INACTIVE }) }}</el-radio-button>
              </el-radio-group>
              <el-input v-model="effectiveQuery" clearable :placeholder="t('operationDiagnostics.effectiveSearch')" />
            </div>

            <el-empty v-if="ready && !effectiveRows.length" :description="t(effective.length ? 'management.noResults' : 'authorizationCenter.noEffectivePermissions')" />
            <el-collapse v-else-if="ready">
              <el-collapse-item v-for="item in effectiveRows" :key="item.permissionCode" :name="item.permissionCode">
                <template #title>
                  <span class="permission-code">{{ item.permissionCode }}</span>
                  <el-tag class="app-status-tag" :type="item.effective ? 'success' : 'info'">
                    {{ t("authorizationCenter." + (item.effective ? "effective" : "inactive")) }}
                  </el-tag>
                </template>
                <div v-for="source in item.sources" :key="source.roleId" class="permission-source">
                  <strong>{{ source.roleName }}</strong>
                  <el-tag size="small" :type="source.effective ? 'success' : 'info'" effect="plain">
                    {{ source.effective ? t("authorizationCenter.effective") : inactiveReason(source.inactiveReason) }}
                  </el-tag>
                  <el-tag v-if="source.scopeType" size="small" type="info" effect="plain">{{ scopeLabel(source.scopeType) }}</el-tag>
                  <span v-if="source.scopeSource">{{ t("authorizationCenter.scopeSources." + source.scopeSource) }}</span>
                  <span v-if="source.organizationIds.length">{{ t("authorizationCenter.organizationCount", { count: source.organizationIds.length }) }}</span>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>
        </section>
      </template>
    </section>
  </div>
</template>

<style scoped>
/* 页面外围留白引用全局内容与区块 Token，局部字段间距和触控高度按原交互保留。 */
.subject-workspace { min-height: 0; height: 100%; display: grid; grid-template-columns: minmax(0, 1.05fr) minmax(360px, 1.15fr); align-items: stretch; overflow: hidden; }
.subject-directory { min-width: 0; min-height: 0; display: flex; flex-direction: column; overflow: hidden; }
.subject-search { display: flex; flex-wrap: wrap; gap: 12px; padding: var(--app-content-padding, 12px); background: var(--el-fill-color-lighter); border-bottom: 1px solid var(--el-border-color-lighter); flex: none; }
.subject-search .el-form-item { margin-bottom: 0; margin-right: 0; }
.subject-search .el-form-item:last-child { margin-left: auto; margin-right: 0; }
.subject-editor { display: flex; flex-direction: column; gap: var(--app-section-gap, 8px); min-width: 0; min-height: 0; overflow: hidden; padding: var(--app-content-padding, 12px); border-left: 1px solid var(--el-border-color); }
.subject-editor h2 { font-size: 15px; margin: 0; font-weight: 600; }
/* 弹框内通过深层选择器覆盖公共表格实际根节点，并由 fitHeight 测量剩余表体高度；分页不随表体滚动。 */
.subject-directory > :deep(.management-table) { flex: 1; min-height: 0; display: flex; flex-direction: column; overflow: hidden; }
.subject-directory :deep(.management-table-surface), .subject-directory :deep(.management-table-surface > .el-card__body) { display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden; }
.subject-directory :deep(.management-table-region) { flex: 1; min-height: 0; overflow: auto; }
.subject-role-panel { flex: none; max-height: 45%; overflow: auto; border-bottom: 1px solid var(--el-border-color-lighter); padding-bottom: 6px; }
.subject-role-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.subject-analysis { display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden; }
.subject-analysis > .el-tabs { flex: none; }
.subject-analysis-scroll { flex: 1; min-height: 0; overflow: auto; display: flex; flex-direction: column; gap: 8px; }
.analysis-toolbar { display: flex; flex-direction: column; gap: 8px; padding-bottom: 4px; }
.analysis-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.status-filter-group { display: flex; flex-wrap: wrap; }
.diag-title { display: flex; align-items: center; gap: 8px; min-width: 0; flex-wrap: wrap; padding-right: 8px; }
.diag-name { font-weight: 500; color: var(--el-text-color-primary); }
.diag-id { font-size: 12px; font-family: monospace; color: var(--el-text-color-secondary); }
.diag-detail { display: flex; flex-direction: column; gap: 8px; padding: 4px 2px; }
.diag-block { display: flex; flex-direction: column; gap: 4px; padding: 8px; border-radius: var(--el-border-radius-base); background: var(--el-fill-color-lighter); }
.diag-block-label { font-size: 12px; font-weight: 600; color: var(--el-text-color-secondary); }
.diag-row { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; font-size: 13px; }
.diag-code { font-family: monospace; font-size: 12px; padding: 1px 6px; border-radius: 4px; background: var(--el-bg-color); border: 1px solid var(--el-border-color-lighter); }
.diag-meta { font-size: 12px; color: var(--el-text-color-regular); }
.diag-reason { font-size: 12px; color: var(--el-color-danger); }
.diag-footnote { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; font-size: 12px; color: var(--el-text-color-secondary); padding-top: 2px; }
.diag-policy { font-family: monospace; }
.subject-editor .el-alert { margin-bottom: var(--app-section-gap, 8px); }
.permission-code { overflow-wrap: anywhere; margin-right: 12px; text-align: left; font-family: monospace; }
.permission-source { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 12px; padding: 6px 0; color: var(--el-text-color-regular); }
@media (max-width: 1100px) {
  .subject-workspace { grid-template-columns: 1fr; grid-template-rows: minmax(280px, 1fr) minmax(360px, 1fr); overflow: auto; }
  .subject-editor { border-left: 0; border-top: 1px solid var(--el-border-color); }
}
@media (max-width: 600px) {
  .subject-directory { min-width: 0; }
  .subject-search { padding: 12px; }
  .subject-search :deep(.el-input) { width: 100%; }
  .subject-editor :deep(.el-button) { min-height: 44px; }
}
</style>
