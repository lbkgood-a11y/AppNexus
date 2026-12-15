<script setup lang="ts">
import { ManagedDialog, ManagementTable, StandardListTemplate, type ManagementColumn } from "@appnexus/ui";
import { ElMessage } from "element-plus";
import { setErrorFeedback } from "@appnexus/ui";
import { AppPagination } from "@appnexus/ui";
import { FloatingError } from "@appnexus/ui";
import { computed, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { administrationApi } from "@/api/administration";
import { http, requestErrorMessage } from "@/utils/http";
import { currentTenant } from "@/utils/tenantContext";
import { displayInstant, refreshDisplayFormat } from "@/utils/displayFormat";

/** 个人中心承载受权租户或平台审计摘要，复用 Element Plus 表格和分页，不请求敏感原值。 */
interface Entry { source: string; eventId: string; actor: string | null; actorName?: string; action: string; actionNameZh?: string | null; actionNameEn?: string | null; target: string | null; traceId: string | null; status: number | null; responseTimeMs: number | null; outcome: string | null; reasonCode: string | null; occurredAt: string }
/** 独立平台入口忽略应用当前租户；个人中心继续使用当前租户上下文。 */
const props = defineProps<{ platformCenter?: boolean }>();
const tenantScope = computed(() => props.platformCenter ? undefined : currentTenant.value);
const traceInput = ref(""), tenantInput = ref("");
const actorInput = ref(""), actionInput = ref(""), outcomeInput = ref("");
const dates = ref<[Date, Date] | null>(null);
const filters = ref<Record<string, string | undefined>>({});
const detail = ref<Entry>();
const detailOpen = ref(false);
const canListTenants = ref(false);
const tenantOptions = ref<{ id: string; name: string }[]>([]);
const tenantLoading = ref(false);
let tenantSearch = 0;

/** 仅在已有租户列表权限时提供名称检索，直接输入 UUID 仍使用原审计权限。 */
async function searchTenants(query: string) {
  if (!canListTenants.value) return;
  const current = ++tenantSearch;
  tenantLoading.value = true;
  try {
    const result = await administrationApi.tenants(1, query.trim());
    if (current === tenantSearch) tenantOptions.value = result.items;
  } catch {
    if (current === tenantSearch) canListTenants.value = false;
  } finally {
    if (current === tenantSearch) tenantLoading.value = false;
  }
}
const { t, te, locale } = useI18n();
const rows = ref<Entry[]>([]), total = ref(0), page = ref(1), loading = ref(false), error = ref("");
/** 服务端固定结果码映射到现有审计界面的本地化文本。 */
const outcomes: Record<string, string> = {
  COMMITTED: "account.auditCommitted",
  PERMISSION_DENIED: "account.auditPermissionDenied",
  BUSINESS_FAILURE: "account.auditBusinessFailure",
  EXECUTION_EXCEPTION: "account.auditExecutionException",
  RESPONDED: "account.auditResponded",
  CALL_FAILED: "account.auditRequestFailed",
  PENDING: "account.auditPending"
};
/** 优先展示服务端从唯一对象声明投影的中英文名称，其次回退静态词典，最后保留稳定操作码。 */
function auditAction(row: Entry): string {
  const localized = locale.value.toLowerCase().startsWith("zh") ? row.actionNameZh : row.actionNameEn;
  if (localized) return localized;
  const key = `account.auditActions.${row.action.replaceAll(".", "_").replaceAll(":", "_")}`;
  if (te(key)) return t(key);
  return row.actionNameZh || row.actionNameEn || t("account.auditUnknownAction", { code: row.action });
}
/** 将固定审计来源编码映射为本地化显示名称。 */
function auditSource(source: string): string {
  const key = `account.auditSources.${source}`;
  return te(key) ? t(key) : source;
}
/** 用与服务器筛选相同的结果定义展示接口和合作方记录。 */
function auditOutcome(row: Entry): string {
  if (row.outcome) return outcomes[row.outcome] ? t(outcomes[row.outcome]) : '—';
  if (row.source !== 'integration' || row.status == null) return '—';
  const code = row.status === 0 ? 'PENDING' : row.status >= 400 ? 'CALL_FAILED' : 'RESPONDED';
  return t(outcomes[code]);
}

/** 展开同一授权摘要；不读取原始载荷或忽略目标字段限制。 */
function openDetail(row: Entry) {
  detail.value = row;
  detailOpen.value = true;
}

/** 复制服务端返回的追踪编号。 */
async function copyTrace(traceId: string) {
  try {
    await navigator.clipboard.writeText(traceId);
    ElMessage.success(t('auditCenter.copied'));
  } catch {
    ElMessage.error(t('auditCenter.copyFailed'));
  }
}

const title = computed(() => t(props.platformCenter ? 'auditCenter.title' : 'account.auditQuery'));
/** 管理列表统一呈现结果、对象及请求细节，列设置仅影响展示。 */
const columns = computed<ManagementColumn[]>(() => [
  { key: 'outcome', label: t('account.auditOutcome'), minWidth: 130 },
  { key: 'action', label: t('account.auditAction'), minWidth: 225 },
  { key: 'source', label: t('account.auditSource'), minWidth: 120 },
  { key: 'actor', label: t('account.auditActor'), minWidth: 180 },
  { key: 'target', label: t('account.auditTarget'), minWidth: 220 },
  { key: 'trace', label: t('account.auditTrace'), minWidth: 260 },
  { key: 'status', label: t('account.auditHttpStatus'), minWidth: 110 },
  { key: 'reason', label: t('account.auditReasonCode'), minWidth: 200 },
  { key: 'elapsed', label: t('account.auditResponseTime'), minWidth: 150 },
  { key: 'time', label: t('account.eventTime'), minWidth: 220 },
  ...(props.platformCenter ? [{ key: 'auditDetail', label: t('auditCenter.detail'), width: 100, fixed: 'right' as const }] : [])
]);
let generation = 0;
/** 有租户只查当前可信租户，无租户走平台受权入口；403 显示明确反馈，不当作空结果。 */
async function load() {
  const current = ++generation;
  detailOpen.value = false; detail.value = undefined;
  loading.value = true; error.value = ""; rows.value = []; total.value = 0;
  try {
    const result = await http.request<{ items: Entry[]; total: number }>("get", tenantScope.value ? "/api/audits" : "/bff/platform/audits", { params: { ...filters.value, page: page.value, pageSize: 20 } });
    if (current !== generation) return; rows.value = result.items; total.value = result.total;
  } catch (cause) { if (current === generation) await setErrorFeedback(error, requestErrorMessage(cause)); }
  finally { if (current === generation) loading.value = false; }
}
/** 应用精确查询条件，重新从第一页加载；租户侧不提交目标租户。 */
function search() {
  filters.value = {
    traceId: traceInput.value.trim() || undefined,
    tenantId: tenantScope.value ? undefined : tenantInput.value.trim() || undefined
  };
  if (props.platformCenter) {
    const range = dates.value;
    const end = range?.[1] ? new Date(range[1]) : undefined;
    if (end) end.setDate(end.getDate() + 1);
    Object.assign(filters.value, {
      eventActor: actorInput.value.trim() || undefined,
      action: actionInput.value.trim() || undefined,
      outcome: outcomeInput.value || undefined,
      from: range?.[0]?.toISOString(), until: end?.toISOString()
    });
  }
  page.value = 1;
  void load();
}
function reset() {
  traceInput.value = tenantInput.value = actorInput.value = actionInput.value = outcomeInput.value = "";
  dates.value = null;
  search();
}
watch(() => tenantScope.value?.tenantId, () => {
  tenantInput.value = "";
  traceInput.value = "";
  search();
}, { flush: "sync" });
onMounted(() => {
  void refreshDisplayFormat();
  void load();
  if (props.platformCenter) {
    void administrationApi.operations().then(operations => {
      canListTenants.value = operations.includes('Tenant.list');
      if (canListTenants.value) void searchTenants("");
    }).catch(() => { canListTenants.value = false; });
  }
});
</script>
<template>
  <StandardListTemplate :class="{ 'audit-center': platformCenter }" :data-card="false"
    :search-title="t('management.queryFor', { name: title })">
    <template #header>
      <p class="m-0 text-[var(--el-text-color-secondary)]" v-if="platformCenter">
        {{ filters.tenantId ? t('auditCenter.tenantScope', { tenantId: filters.tenantId }) : t('auditCenter.platformScope') }}
      </p>
      <p class="m-0 text-[var(--el-text-color-secondary)]" v-else>{{ t("account.auditHint") }}</p>
    </template>
    <template #search>
    <el-form inline class="management-filter" @submit.prevent="search">
      <el-form-item :label="t('account.auditTrace')">
        <el-input v-model="traceInput" :aria-label="t('account.auditTrace')" clearable />
      </el-form-item>
      <el-form-item v-if="!tenantScope" :label="t(platformCenter && canListTenants ? 'auditCenter.tenant' : 'account.auditTenantId')">
        <el-select v-if="platformCenter && canListTenants" v-model="tenantInput" class="min-w-44" filterable remote allow-create clearable
          :aria-label="t('auditCenter.tenant')" :placeholder="t('auditCenter.tenantPlaceholder')"
          :remote-method="searchTenants" :loading="tenantLoading">
          <el-option v-for="tenant in tenantOptions" :key="tenant.id" :label="tenant.name" :value="tenant.id" />
        </el-select>
        <el-input v-else v-model="tenantInput" :aria-label="t('account.auditTenantId')" clearable />
      </el-form-item>
      <template v-if="platformCenter">
        <el-form-item :label="t('auditCenter.dates')">
          <el-date-picker v-model="dates" type="daterange" :start-placeholder="t('auditCenter.from')"
            :end-placeholder="t('auditCenter.until')" />
        </el-form-item>
        <el-form-item :label="t('auditCenter.actor')">
          <el-input v-model="actorInput" :aria-label="t('auditCenter.actor')" clearable />
        </el-form-item>
        <el-form-item :label="t('auditCenter.actionCode')">
          <el-input v-model="actionInput" :aria-label="t('auditCenter.actionCode')" clearable />
        </el-form-item>
        <el-form-item :label="t('account.auditOutcome')">
          <el-select v-model="outcomeInput" class="min-w-44" :aria-label="t('account.auditOutcome')"
            :placeholder="t('auditCenter.allOutcomes')" clearable>
            <el-option v-for="(text, key) in outcomes" :key="key" :label="t(text)" :value="key" />
          </el-select>
        </el-form-item>
      </template>
      <el-form-item class="management-filter-actions">
        <el-button v-if="tenantScope" v-operation="'AuditEvent.list'" native-type="submit" type="primary" :loading="loading">{{ t('account.auditSearch') }}</el-button>
        <el-button v-else v-operation="'AuditEvent.platformList'" native-type="submit" type="primary" :loading="loading">{{ t('account.auditSearch') }}</el-button>
        <el-button v-if="platformCenter" v-operation="'AuditEvent.platformList'" @click="reset">{{ t('management.reset') }}</el-button>
      </el-form-item>
    </el-form>
    </template>
    <template #feedback>
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
    </template>
    <template #table>
      <ManagementTable :title="title" :rows="rows" :columns="columns" :loading="loading" :total="total"
        :empty-text="t(error ? 'account.logsRetry' : 'account.noLogs')" :paginate-locally="false"
        :excel-export="false" @refresh="load">
        <template #action="{ row }"><span :title="row.action">{{ auditAction(row) }}</span></template>
        <template #source="{ row }">{{ auditSource(row.source) }}</template>
        <template #actor="{ row }">{{ row.source === 'integration' ? row.actor || '—' : row.actorName || t(row.actor ? 'referenceName.unavailable' : 'recordAudit.unknownActor') }}</template>
        <template #target="{ row }">{{ row.target || '—' }}</template>
        <template #trace="{ row }">{{ row.traceId || '—' }}</template>
        <template #outcome="{ row }">{{ auditOutcome(row) }}</template>
        <template #status="{ row }">{{ row.status && row.status >= 100 ? row.status : '—' }}</template>
        <template #reason="{ row }">{{ row.reasonCode || '—' }}</template>
        <template #elapsed="{ row }">{{ row.responseTimeMs == null ? '—' : t('account.auditMilliseconds', { value: row.responseTimeMs }) }}</template>
        <template #time="{ row }">{{ displayInstant(row.occurredAt, locale) }}</template>
        <template #auditDetail="{ row }">
          <el-button v-operation="'AuditEvent.platformList'" link type="primary" @click="openDetail(row)">{{ t('auditCenter.detail') }}</el-button>
        </template>
        <template #pagination>
          <AppPagination :current-page="page" :page-size="20" :total="total" :disabled="loading || !!error"
            layout="total, prev, pager, next" @current-change="value => { page = value; load(); }" />
        </template>
      </ManagementTable>
    <ManagedDialog v-if="platformCenter" v-model="detailOpen" :title="t('auditCenter.detail')" width="min(50rem, 96vw)">
      <el-descriptions v-if="detail" :column="1" border>
        <el-descriptions-item :label="t('account.auditAction')">{{ auditAction(detail) }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditSource')">{{ auditSource(detail.source) }}</el-descriptions-item>
        <el-descriptions-item :label="t('auditCenter.actionCode')">{{ detail.action }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditActor')">{{ detail.actorName || detail.actor || '—' }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditTarget')">{{ detail.target || '—' }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.eventTime')">{{ displayInstant(detail.occurredAt, locale) }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditOutcome')">{{ auditOutcome(detail) }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditReasonCode')">{{ detail.reasonCode || '—' }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditHttpStatus')">{{ detail.status && detail.status >= 100 ? detail.status : '—' }}</el-descriptions-item>
        <el-descriptions-item :label="t('account.auditResponseTime')">
          {{ detail.responseTimeMs == null ? '—' : t('account.auditMilliseconds', { value: detail.responseTimeMs }) }}
        </el-descriptions-item>
        <el-descriptions-item :label="t('account.auditTrace')">
          {{ detail.traceId || '—' }}
          <el-button v-if="detail.traceId" v-operation="'AuditEvent.platformList'" link type="primary"
            @click="copyTrace(detail.traceId)">{{ t('auditCenter.copyTrace') }}</el-button>
        </el-descriptions-item>
      </el-descriptions>
    </ManagedDialog>
    </template>
  </StandardListTemplate>
</template>
