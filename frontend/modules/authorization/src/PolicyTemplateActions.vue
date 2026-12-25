<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox } from "element-plus";
import { FloatingError, InfoHint, setErrorFeedback } from "@appnexus/ui";
import { REASON_PRESET_KEYS } from "./authorizationUx";
import type { AuthorizationCenterApi, PolicyTemplate } from "./index";

/**
 * 角色策略模板保存与应用面板（收纳在授权中心模板弹框中）；
 * 仅操作当前已持久化的角色快照，存在未保存草稿时明确提示并阻止误用。
 */
const props = defineProps<{
  api: AuthorizationCenterApi;
  roleId: string;
  version: number;
  busy: boolean;
  dirty: boolean;
  reason: string;
  errorText: (error: unknown) => string;
}>();
const emit = defineEmits<{ applied: [] }>();
const { t } = useI18n();
const templates = ref<PolicyTemplate[]>([]);
const selected = ref("");
const name = ref("");
const applyReason = ref(props.reason);
const error = ref("");
const loading = ref(false);
const saving = ref(false);
let generation = 0;

watch(() => props.reason, value => {
  if (!applyReason.value.trim() && value.trim()) applyReason.value = value;
});

/** 切换角色只显示当前域模板，旧响应不覆盖新上下文，失败禁写。 */
async function load() {
  const current = ++generation;
  loading.value = true;
  error.value = "";
  templates.value = [];
  selected.value = "";
  if (!props.roleId || !props.api.templates) {
    loading.value = false;
    return;
  }
  try {
    const values = await props.api.templates.list(props.roleId);
    if (current === generation) templates.value = values;
  } catch (cause) {
    if (current === generation) await setErrorFeedback(error, props.errorText(cause));
  } finally {
    if (current === generation) loading.value = false;
  }
}

/** 保存当前已持久化角色快照，未保存的编辑必须先完成，不能制造模板已包含草稿的误解。 */
async function save() {
  if (!props.api.templates || !name.value.trim() || props.dirty) return;
  saving.value = true;
  error.value = "";
  try {
    await props.api.templates.save(props.roleId, name.value.trim());
    name.value = "";
    await load();
    ElMessage.success(t("authorizationCenter.templateSaved"));
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

/** 模板应用是完整覆盖，显式确认并使用当前角色版本，失败后由用户重读。 */
async function apply() {
  const reasonText = applyReason.value.trim();
  if (!props.api.templates || !selected.value || props.dirty || !reasonText) return;
  try {
    await ElMessageBox.confirm(t("authorizationCenter.templateWarning"), t("authorizationCenter.templates"), {
      type: "warning",
      confirmButtonText: t("authorizationCenter.applyTemplate"),
      cancelButtonText: t("organization.cancel")
    });
  } catch {
    return;
  }
  saving.value = true;
  error.value = "";
  try {
    await props.api.templates.apply(props.roleId, selected.value, props.version, reasonText);
    applyReason.value = "";
    emit("applied");
    ElMessage.success(t("authorizationCenter.saved"));
  } catch (cause) {
    await setErrorFeedback(error, props.errorText(cause));
  } finally {
    saving.value = false;
  }
}

watch(() => props.roleId, load, { immediate: true });
/** 同一组件按当前授权域选择真实模板接口操作，身份不作为服务端授权输入。 */
const templateSaveOperation = computed(() =>
  location.hash.includes("/platform/") ? "AuthorizationTemplate.savePlatform" : "AuthorizationTemplate.saveTenant"
);
const templateApplyOperation = computed(() =>
  location.hash.includes("/platform/") ? "AuthorizationTemplate.applyPlatform" : "AuthorizationTemplate.applyTenant"
);
</script>

<template>
  <section v-if="api.templates" v-loading="loading" class="template-actions">
    <el-alert
      v-if="dirty"
      type="warning"
      :title="t('authorizationCenter.templateDirtyNotice')"
      :closable="false"
      show-icon
    />
    <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false">
      <el-button link @click="load">{{ t("account.retry") }}</el-button>
    </FloatingError>

    <div class="template-card">
      <h3>
        {{ t("authorizationCenter.saveTemplate") }}
        <InfoHint :content="t('authorizationCenter.templateHint')" />
      </h3>
      <el-form label-position="top" class="business-border-label-form" @submit.prevent="save">
        <el-form-item :label="t('authorizationCenter.templateName')" required>
          <el-input v-model="name" :maxlength="100" clearable :disabled="busy || loading || saving || dirty" />
        </el-form-item>
        <div class="template-card-actions">
          <el-tooltip :disabled="!dirty" :content="t('authorizationCenter.templateDirtyNotice')">
            <span>
              <el-button
                v-operation="templateSaveOperation"
                type="primary"
                :loading="saving"
                :disabled="busy || loading || dirty || !name.trim() || !!error"
                native-type="submit"
              >
                {{ t("authorizationCenter.saveTemplate") }}
              </el-button>
            </span>
          </el-tooltip>
        </div>
      </el-form>
    </div>

    <div class="template-card">
      <h3>{{ t("authorizationCenter.applyTemplate") }}</h3>
      <el-form label-position="top" class="business-border-label-form" @submit.prevent="apply">
        <el-form-item :label="t('authorizationCenter.templates')" required>
          <el-select
            v-model="selected"
            filterable
            clearable
            :disabled="busy || loading || saving || dirty"
            class="template-select"
          >
            <el-option v-for="item in templates" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('authorizationCenter.reason')" required>
          <el-input
            v-model="applyReason"
            :maxlength="500"
            clearable
            :disabled="busy || loading || saving || dirty"
          />
          <div class="reason-presets">
            <span class="reason-presets-label">{{ t("authorizationCenter.reasonPresetsLabel") }}</span>
            <el-button
              v-for="preset in REASON_PRESET_KEYS"
              :key="preset"
              size="small"
              plain
              :disabled="busy || loading || saving || dirty"
              @click="applyReason = t('authorizationCenter.reasonPresets.' + preset)"
            >
              {{ t("authorizationCenter.reasonPresets." + preset) }}
            </el-button>
          </div>
        </el-form-item>
        <div class="template-card-actions">
          <el-tooltip :disabled="!dirty" :content="t('authorizationCenter.templateDirtyNotice')">
            <span>
              <el-button
                v-operation="templateApplyOperation"
                type="warning"
                :loading="saving"
                :disabled="busy || loading || dirty || !selected || !applyReason.trim() || !!error"
                native-type="submit"
              >
                {{ t("authorizationCenter.applyTemplate") }}
              </el-button>
            </span>
          </el-tooltip>
        </div>
      </el-form>
    </div>
  </section>
</template>

<style scoped>
.template-actions { display: flex; flex-direction: column; gap: 12px; min-width: 0; }
.template-card { padding: 12px; border: 1px solid var(--el-border-color-lighter); border-radius: var(--el-border-radius-base); background: var(--el-bg-color); display: flex; flex-direction: column; gap: 10px; }
.template-card h3 { display: flex; align-items: center; gap: 4px; font-size: var(--el-font-size-base); font-weight: 600; margin: 0; }
.template-card .el-form-item { margin-bottom: 10px; }
.template-select { width: 100%; }
.template-card-actions { display: flex; justify-content: flex-end; }
.reason-presets { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 6px; }
.reason-presets-label { font-size: 12px; color: var(--el-text-color-secondary); }
@media (max-width: 700px) {
  .template-card-actions :deep(.el-button) { min-height: 44px; width: 100%; }
}
</style>
