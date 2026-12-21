<script setup lang="ts">
import { InfoHint } from "@appnexus/ui";
import { computed, ref, useId } from "vue";
import { AppIcon } from "@appnexus/icons";
import { workflowNodeIcons } from "./nodeIcons";
import { useI18n } from "vue-i18n";
import { ElMessage } from "element-plus";
import WorkflowCanvas from "./WorkflowCanvas.vue";
import {
  businessModel,
  appendBusinessReview,
  removeBusinessReview,
} from "./businessConfiguration";
import type { BusinessConfiguration, Capability, Edge, WorkflowModel } from "./index";

/** 业务审批配置组合视图；只编辑受控图和目录内能力，保存发布由父设计器统一完成。 */
const props = defineProps<{
  catalog: BusinessConfiguration;
  /** 可用业务能力目录，用于在同对象存在多个审批契约时展示具体用途标签。 */
  businesses?: Capability[];
  disabled: boolean;
  /** 最近一次真实校验的结果；null 表示当前草稿尚未校验。 */
  validation: string[] | null;
}>();
const model = defineModel<WorkflowModel>({ required: true });
const { t, locale } = useI18n();
const label = (value: { nameZh: string; nameEn: string }) =>
  locale.value.startsWith("en") ? value.nameEn : value.nameZh;
/** 同对象可能声明新建、变更、终止等多个审批契约，下拉选项需附带能力或用途以防混淆。 */
const documentLabel = (doc: BusinessConfiguration["documents"][number]) => {
  const objectName = label(doc.profile);
  const capabilityName = props.businesses?.find((b) => b.key === doc.capability)?.name;
  if (capabilityName && capabilityName !== objectName) {
    return `${objectName} · ${capabilityName}`;
  }
  return doc.profile.purpose ? `${objectName} · ${doc.profile.purpose}` : objectName;
};
const document = computed(() =>
  props.catalog.documents.find(
    (d) =>
      d.capability === model.value.entryCapability &&
      d.profile.objectType === model.value.objectType &&
      d.profile.purpose === model.value.purpose,
  ),
);
const profile = computed(() => document.value?.profile);
const reviews = computed(() =>
  model.value.nodes.filter((n) => n.kind === "REVIEW"),
);
const conditions = computed(() =>
  model.value.edges.filter(
    (e) =>
      !e.defaultEdge &&
      model.value.nodes.some((n) => n.id === e.from && n.kind === "CHOICE"),
  ),
);
const sectionId = useId();
const sections = [
  { key: "basic", description: "basicDescription", label: "documentTitle", icon: "document" },
  { key: "reviews", description: "reviewsDescription", label: "reviewTitle", icon: "user" },
  { key: "routing", description: "routingDescription", label: "conditionsTitle", icon: "branch" },
  { key: "outcomes", description: "outcomesDescription", label: "outcomeTitle", icon: "check" },
] as const;
const visibleSections = computed(() => profile.value ? sections : sections.slice(0, 1));
const openReviews = ref(reviews.value.slice(0, 1).map(review => review.id));
const previewTab = ref("graph");

/** 仅将无分支、无环且覆盖全部节点的拓扑画成纵向流程；其余使用真实拓扑画布。 */
const linearPreview = computed(() => {
  const { nodes, edges } = model.value;
  const next = nodes.find(node => node.kind === "START");
  if (!next || edges.length !== nodes.length - 1) return null;
  const sequence = [next];
  const visited = new Set([next.id]);
  while (sequence.length < nodes.length) {
    const outgoing = edges.filter(edge => edge.from === sequence.at(-1)?.id);
    if (outgoing.length !== 1) return null;
    const target = nodes.find(node => node.id === outgoing[0].to);
    if (!target || visited.has(target.id)) return null;
    visited.add(target.id);
    sequence.push(target);
  }
  return sequence.at(-1)?.kind === "END" ? sequence : null;
});
/** 仅在审批卡片覆盖全部中间节点时展示首尾摘要，避免隐藏其他节点类型。 */
const approvalSequence = computed(() =>
  linearPreview.value?.length === reviews.value.length + 2 ? linearPreview.value : null,
);
const options = computed(() => props.catalog.options);
/** 必需结果直接来自业务契约；旧草稿缺项即时提示，禁止静默补齐后假装已配置。 */
const requiredResults = computed(() => [...new Set(profile.value?.outcomes.map(outcome => outcome.result) || [])]);
const outcomeError = (result: string) => profile.value?.outcomes.some(outcome =>
  outcome.result === result && outcome.capability === model.value.terminalActions[result])
  ? '' : t('businessWorkflow.requiredOutcome');
const nameOf = (id: string) =>
  model.value.nodes.find((n) => n.id === id)?.name || id;
function selectDocument(key: string) {
  if (props.disabled || model.value.entryCapability) return;
  const doc = props.catalog.documents.find((d) => d.capability === key);
  if (!doc) return;
  model.value = businessModel(key, doc.profile, {
    title: label(doc.profile) + t("businessWorkflow.approvalSuffix"),
    start: t("businessWorkflow.start"),
    review: t("businessWorkflow.review"),
    end: t("businessWorkflow.end"),
  });
  openReviews.value = reviews.value.slice(0, 1).map(review => review.id);
}
function addReview(conditional: boolean) {
  if (props.disabled || !profile.value) return;
  const review = appendBusinessReview(
    model.value,
    conditional,
    {
      review: t("businessWorkflow.review"),
      choice: t("businessWorkflow.condition"),
      merge: t("businessWorkflow.merge"),
    },
    profile.value.fields[0]?.key,
    profile.value.accountOnlyApproval,
  );
  if (!review) ElMessage.warning(t("businessWorkflow.complexGraph"));
  else {
    openReviews.value.push(review.id);
    if (!conditional) return;
    const edge = model.value.edges.find(e => e.to === review.id && e.field);
    if (edge) changeField(edge);
  }
}
function changeField(edge: Edge) {
  edge.operator = fieldType(edge) === "NUMBER" ? "NUM_EQ" : "EQ";
  edge.value = "";
}
function removeReview(id: string) {
  if (!props.disabled && !removeBusinessReview(model.value, id))
    ElMessage.warning(t("businessWorkflow.complexGraph"));
}
function operators(edge: Edge) {
  return profile.value?.fields.find((f) => f.key === edge.field)?.type ===
    "NUMBER"
    ? ["NUM_EQ", "NUM_NE", "GT", "GE", "LT", "LE", ...(edge.operator === "EQ" || edge.operator === "NE" ? [edge.operator] : [])]
    : ["EQ", "NE"];
}
function fieldType(edge: Edge) {
  return profile.value?.fields.find((f) => f.key === edge.field)?.type;
}
function setOutcome(result: string, capability?: string) {
  if (props.disabled) return;
  if (capability) model.value.terminalActions[result] = capability;
  else delete model.value.terminalActions[result];
}
</script>

<template>
  <div class="business-configuration">
    <nav class="business-configuration-nav" :aria-label="t('businessWorkflow.businessView')">
      <el-anchor container=".workflow-editor-dialog .designer" :offset="8" select-scroll-top @click.prevent>
        <el-anchor-link v-for="section in visibleSections" :key="section.key"
          :href="`#${sectionId}-${section.key}`">
          <span class="business-nav-label">
            <AppIcon class="business-nav-icon" :name="section.icon" :size="15" />
            <span class="business-step-copy">
              <strong>{{ t("businessWorkflow." + section.label) }}</strong>
              <small>{{ t("businessWorkflow." + section.description) }}</small>
            </span>
          </span>
        </el-anchor-link>
      </el-anchor>
    </nav>
    <div class="business-configuration-form">
      <el-form class="business-config-form" label-position="top" :disabled="disabled">
        <section :id="`${sectionId}-basic`" class="business-section">
        <h2>{{ t("businessWorkflow.documentTitle") }}<InfoHint v-if="profile" :content="
              locale.startsWith('en')
                ? profile.descriptionEn
                : profile.descriptionZh
            " /></h2>
          <div class="business-fields">

          <el-form-item v-if="profile" :label="t('workflow.name')" required
            ><el-input v-model="model.name" maxlength="100"
          /></el-form-item>
        <el-form-item :label="t('businessWorkflow.document')" required>
          <el-select
            :model-value="document?.capability"
            :disabled="!!model.entryCapability || disabled"
            @change="selectDocument"
          >
            <el-option
              v-for="doc in catalog.documents"
              :key="doc.capability"
              :value="doc.capability"
              :label="documentLabel(doc)"
            />
          </el-select>
        </el-form-item>
        <el-empty
          v-if="!catalog.documents.length"
          :description="t('businessWorkflow.noDocuments')"
        />
          </div>
        </section>
        <template v-if="profile">
          <section :id="`${sectionId}-reviews`" class="business-section">
            <header class="business-section-heading">
              <h2>{{ t("businessWorkflow.reviewTitle") }}</h2>
              <el-button :disabled="disabled" @click="addReview(false)">{{ t("businessWorkflow.addReview") }}</el-button>
            </header>
          <div v-if="approvalSequence" class="business-step-boundary">
            <AppIcon :name="workflowNodeIcons.START" :size="18" />
            <span class="business-step-copy">
              <strong>{{ approvalSequence[0].name }}</strong>
              <small>{{ t("businessWorkflow.startDescription") }}</small>
            </span>
          </div>
          <el-collapse v-model="openReviews" class="business-step-list">
          <el-collapse-item v-for="review in reviews" :key="review.id" :name="review.id">
            <template #title>
              <span class="business-review-heading">
                <AppIcon class="business-review-icon" :name="workflowNodeIcons.REVIEW" :size="17" />
                <span class="business-step-copy">
                  <strong>{{ review.name || t("businessWorkflow.stepName") }}</strong>
                  <small>{{ t("businessWorkflow.reviewsDescription") }}</small>
                </span>
              </span>
            </template>
            <div class="business-rule business-review-fields">
            <el-form-item :label="t('businessWorkflow.stepName')" required
              ><el-input v-model="review.name" maxlength="100"
            /></el-form-item>
            <el-form-item :label="t('workflow.completion')"
              ><el-select v-model="review.completion"
                ><el-option
                  v-for="value in ['ALL', 'ANY', 'SEQUENTIAL']"
                  :key="value"
                  :value="value"
                  :label="t('workflow.completions.' + value)" /></el-select
            ></el-form-item>
            <el-form-item class="business-review-wide" :label="t('businessWorkflow.approvers')" required>
              <template #label>
                <span class="business-review-heading">{{ t("businessWorkflow.approvers") }}
                  <InfoHint :content="t(profile?.accountOnlyApproval ? 'businessWorkflow.accountApproverHint' : 'businessWorkflow.leaderHint')" />
                </span>
              </template>
              <div
                v-for="(person, index) in review.people"
                :key="index"
                class="business-person"
              >
                <el-select
                  v-model="person.kind"
                  :aria-label="t('businessWorkflow.approverRule')"
                  @change="person.reference = ''"
                >
                  <el-option
                    v-for="kind in (profile?.accountOnlyApproval ? ['MEMBER'] : ['LEADER', 'MEMBER', 'POSITION'])"
                    :key="kind"
                    :value="kind"
                    :label="t(profile?.accountOnlyApproval ? 'businessWorkflow.tenantUser' : 'businessWorkflow.people.' + kind)"
                  />
                </el-select>
                <el-select
                  v-if="person.kind !== 'LEADER'"
                  v-model="person.reference"
                  filterable
                  :aria-label="t(profile?.accountOnlyApproval ? 'businessWorkflow.selectTenantUser' : 'businessWorkflow.approverName')"
                >
                  <el-option
                    v-if="
                      person.reference &&
                      !(
                        person.kind === 'MEMBER'
                          ? options.members
                          : options.positions
                      ).some((p) => p.id === person.reference)
                    "
                    :value="person.reference"
                    :label="t('businessWorkflow.unavailablePerson')"
                    disabled
                  />
                  <el-option
                    v-for="option in person.kind === 'MEMBER'
                      ? options.members
                      : options.positions"
                    :key="option.id"
                    :value="option.id"
                    :label="option.name"
                  />
                </el-select>
                <el-button
                  :disabled="disabled || review.people.length === 1"
                  @click="review.people.splice(index, 1)"
                  >{{ t("workflow.remove") }}</el-button
                >
              </div>
            </el-form-item>
            <div class="business-review-footer business-review-wide">
              <div class="business-review-actions">
                <el-button :disabled="disabled" @click="review.people.push({ kind: 'MEMBER', reference: '' })">
                  {{ t("businessWorkflow.addApprover") }}
                </el-button>
                <el-checkbox v-model="review.allowSelf" :disabled="profile?.accountOnlyApproval">
                  {{ t("businessWorkflow.selfApproval") }}
                </el-checkbox>
                <InfoHint :content="t('businessWorkflow.nodeActionHint')" />
              </div>
              <el-popconfirm
              :title="t('businessWorkflow.removeConfirm')"
              width="min(320px, calc(100vw - 32px))"
              :confirm-button-text="t('businessWorkflow.removeReview')"
              :cancel-button-text="t('organization.cancel')"
              confirm-button-type="danger"
              cancel-button-type="default"
              icon-color="var(--el-color-danger)"
              @confirm="removeReview(review.id)"
              ><template #reference
                ><el-button
                  type="danger"
                  plain
                  :disabled="disabled || reviews.length <= 1"
                  >{{ t("businessWorkflow.removeReview") }}</el-button
                ></template
              ></el-popconfirm
            >
            </div>
            </div>
          </el-collapse-item>
          </el-collapse>
          <div v-if="approvalSequence" class="business-step-boundary">
            <AppIcon :name="workflowNodeIcons.END" :size="18" />
            <span class="business-step-copy">
              <strong>{{ approvalSequence.at(-1)?.name }}</strong>
              <small>{{ t("businessWorkflow.endDescription") }}</small>
            </span>
          </div>
          </section>
          <section :id="`${sectionId}-routing`" class="business-section">
            <header class="business-section-heading">
              <h2>{{ t("businessWorkflow.conditionsTitle") }}</h2>
            <el-button :disabled="disabled || !profile.fields.length" @click="addReview(true)">{{ t("businessWorkflow.addConditionalReview") }}</el-button>
            </header>
          <p class="business-explanation">
            {{ t("businessWorkflow.conditionHint") }}
          </p>
          <p v-if="!conditions.length" class="business-routing-empty">
            <AppIcon name="branch" :size="16" />
            {{ t("businessWorkflow.noConditions") }}
          </p>
          <div
            v-for="(edge, index) in conditions"
            :key="index"
            class="business-rule"
          >
            <h3>{{ nameOf(edge.from) }}</h3>
            <el-form-item :label="t('businessWorkflow.field')" required
              ><el-select v-model="edge.field" @change="changeField(edge)"
                ><el-option
                  v-for="field in profile.fields"
                  :key="field.key"
                  :value="field.key"
                  :label="
                    label(field) +
                    ((locale.startsWith('en') ? field.unitEn : field.unitZh)
                      ? ' (' +
                        (locale.startsWith('en')
                          ? field.unitEn
                          : field.unitZh) +
                        ')'
                      : '')
                  " /></el-select
            ></el-form-item>
            <el-form-item :label="t('businessWorkflow.operator')" required
              ><el-select
                :model-value="edge.operator || 'EQ'"
                @update:model-value="edge.operator = $event"
                ><el-option
                  v-for="operator in operators(edge)"
                  :key="operator"
                  :value="operator"
                  :label="
                    t('businessWorkflow.operators.' + operator)
                  " /></el-select
            ></el-form-item>
            <el-form-item :label="t('businessWorkflow.value')" required>
              <el-select
                v-if="fieldType(edge) === 'BOOLEAN'"
                v-model="edge.value"
                ><el-option
                  value="true"
                  :label="t('businessWorkflow.yes')" /><el-option
                  value="false"
                  :label="t('businessWorkflow.no')"
              /></el-select>
              <el-input
                v-else
                v-model="edge.value"
                maxlength="100"
                :inputmode="fieldType(edge) === 'NUMBER' ? 'decimal' : 'text'"
              />
            </el-form-item>
            <p>{{ t("businessWorkflow.then") }} {{ nameOf(edge.to) }}</p>
            <p
              v-if="
                model.edges.find((e) => e.from === edge.from && e.defaultEdge)
              "
            >
              {{ t("businessWorkflow.otherwise") }}
              {{
                nameOf(
                  model.edges.find(
                    (e) => e.from === edge.from && e.defaultEdge,
                  )!.to,
                )
              }}
            </p>
          </div>
          </section>
          <section :id="`${sectionId}-outcomes`" class="business-section">
          <h2>{{ t("businessWorkflow.outcomeTitle") }}</h2>
          <p class="business-explanation">{{ t("businessWorkflow.deliveryHint") }}</p>
          <div class="business-fields">
          <el-form-item
            v-for="result in requiredResults"
            :key="result"
            :label="t('workflow.states.' + result)"
            :error="outcomeError(result)"
            required
          >
            <el-select
              :model-value="model.terminalActions[result]"
              @change="(value) => setOutcome(result, value)"
              ><el-option
                v-for="outcome in profile.outcomes.filter(
                  (o) => o.result === result,
                )"
                :key="outcome.capability"
                :value="outcome.capability"
                :label="label(outcome)"
            /></el-select>
          </el-form-item>
          <el-form-item v-if="requiredResults.includes('WITHDRAWN')" :label="t('workflow.withdrawalCapability')" required
            :error="model.withdrawalCapability === profile.withdrawalCapability && model.withdrawalCapability ? '' : t('businessWorkflow.requiredWithdrawal')">
           <el-select v-model="model.withdrawalCapability" :disabled="disabled">
            <el-option v-if="profile.withdrawalCapability" :value="profile.withdrawalCapability" :label="t('businessWorkflow.contractWithdrawal')" />
           </el-select>
          </el-form-item>
          </div>
          </section>
        </template>
      </el-form>
    </div>
    <aside v-if="profile" class="business-configuration-preview">
      <section class="business-section">
        <h2>{{ t("businessWorkflow.overview") }}<InfoHint :content="t('businessWorkflow.versionHint')" /></h2>
        <el-tabs v-model="previewTab" stretch>
          <el-tab-pane name="graph" :label="t('workflow.graph')">
            <ol v-if="linearPreview" class="business-flow-sequence">
              <li v-for="(step, index) in linearPreview" :key="step.id">
                <div class="business-flow-node" :data-kind="step.kind" :class="{ 'is-expanded-review': openReviews.includes(step.id) }">
                  <AppIcon :name="workflowNodeIcons[step.kind]" :size="19" />
                  <span><strong>{{ step.name }}</strong><small>{{ t('workflow.kinds.' + step.kind) }}</small></span>
                </div>
                <AppIcon v-if="index + 1 < linearPreview.length" name="arrowDown" :size="18" />
              </li>
            </ol>
            <div v-else class="business-graph-scroll">
              <WorkflowCanvas :model="model" selected="" :zoom="0.55" @select="() => {}" />
            </div>
          </el-tab-pane>
          <el-tab-pane name="steps" :label="t('businessWorkflow.stepList')">
            <ol class="business-step-summary">
              <li v-for="step in linearPreview || model.nodes" :key="step.id">
                <AppIcon :name="workflowNodeIcons[step.kind]" :size="17" />
                <span>{{ step.name }}</span>
              </li>
            </ol>
          </el-tab-pane>
        </el-tabs>
      </section>
      <section class="business-section">
        <h2>{{ t("businessWorkflow.validationTitle") }}</h2>
        <div>
          <el-tag :type="validation === null ? 'info' : validation.length ? 'warning' : 'success'">
            {{ t(validation === null ? "businessWorkflow.notValidated" : validation.length ? "workflow.validationFailed" : "workflow.validationPassed") }}
          </el-tag>
        </div>
      </section>
      <section class="business-section">
        <h2>{{ t("businessWorkflow.flowInformation") }}</h2>
        <dl class="business-flow-facts">
          <dt>{{ t("workflow.mode") }}</dt><dd>{{ t("workflow.modes." + model.mode) }}</dd>
          <dt>{{ t("businessWorkflow.document") }}</dt><dd>{{ label(profile) }}</dd>
        </dl>
      </section>
    </aside>
  </div>
</template>

<style scoped>
/* 导航与预览在同一滚动容器内保持可见，分区沿用全局间距和主题边框。 */
.business-configuration {
  --workflow-config-control-height: 32px;
  display: grid;
  grid-template-columns: clamp(144px, 15%, 208px) minmax(0, 1fr) clamp(240px, 25%, 340px);
  align-items: start;
  gap: var(--app-section-gap, 8px);
  padding: var(--app-content-padding, 8px);
  min-height: 100%;
  box-sizing: border-box;
  background: var(--el-bg-color-page);
}
.business-configuration-nav,
.business-configuration-preview {
  position: sticky;
  top: var(--app-content-padding, 8px);
  min-width: 0;
}
.business-configuration-nav :deep(.el-anchor) {
  --el-anchor-padding-indent: 8px;
  background: transparent;
}
.business-configuration-nav :deep(.el-anchor__link) {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px;
  border-radius: var(--el-border-radius-base);
}
.business-configuration-nav :deep(.el-anchor__link.is-active) {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.business-nav-label,
.business-review-heading,
.business-review-actions,
.business-step-boundary,
.business-routing-empty {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.business-nav-label,
.business-review-heading {
  max-width: 100%;
  overflow-wrap: anywhere;
}
.business-step-copy {
  display: grid;
  min-width: 0;
  gap: 2px;
  line-height: 1.35;
  white-space: normal;
  overflow-wrap: anywhere;
}
.business-step-copy small {
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-extra-small);
}
.business-nav-icon,
.business-review-icon {
  color: var(--el-color-primary);
}
.business-configuration-form,
.business-configuration-preview,
.business-configuration-form > :deep(.el-form) {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
}
.business-section {
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
  padding: var(--app-content-padding, 8px);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-card-radius, 8px);
  background: var(--el-bg-color);
}
.business-configuration-preview .business-section {
  background: color-mix(in srgb, var(--el-bg-color) 96%, var(--el-color-primary) 4%);
}
.business-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--app-section-gap, 8px);
}
.business-configuration-form :deep(.el-form-item) {
  min-width: 0;
  margin-bottom: 0;
}
/* 业务编排使用标准顶部标签；控件可独立对齐，错误提示占自己的行。 */
.business-config-form :deep(.el-form-item__label) {
  height: auto;
  line-height: 1.4;
  margin-bottom: 4px;
}
.business-config-form :deep(.el-form-item__content) {
  min-width: 0;
  line-height: var(--workflow-config-control-height);
}
.business-config-form :deep(.el-input__wrapper),
.business-config-form :deep(.el-select__wrapper) {
  box-sizing: border-box;
  min-height: var(--workflow-config-control-height);
}
.business-config-form :deep(.el-input__inner) {
  height: calc(var(--workflow-config-control-height) - 2px);
}
.business-config-form :deep(.el-form-item__error) {
  position: static;
  flex-basis: 100%;
  line-height: 1.35;
}
.business-config-form :deep(.el-button) {
  min-height: var(--workflow-config-control-height);
}
.business-section :is(h2, h3, p, dl) {
  margin: 0;
}
.business-section h2 {
  font-size: var(--el-font-size-medium);
}
.business-rule h3 {
  font-size: var(--el-font-size-base);
}
.business-step-list {
  display: flex;
  flex-direction: column;
  gap: var(--app-section-gap, 8px);
  --el-collapse-border-color: transparent;
  --el-collapse-header-height: 48px;
}
.business-step-list :deep(.el-collapse-item) {
  overflow: hidden;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.business-step-list :deep(.el-collapse-item.is-active) {
  border-color: var(--el-color-primary-light-5);
}
.business-step-list :deep(.el-collapse-item__header) {
  padding-inline: var(--app-content-padding, 8px);
  gap: 8px;
  min-height: var(--el-collapse-header-height);
  height: auto;
}
.business-step-list :deep(.el-collapse-item__header.is-active) {
  background: var(--el-color-primary-light-9);
}
.business-step-list :deep(.el-collapse-item__content) {
  padding: 0;
}
.business-step-list .business-rule {
  border: 0;
  border-radius: 0;
}
.business-rule {
  display: grid;
  gap: var(--app-section-gap, 8px);
  padding: var(--app-content-padding, 8px);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}
.business-step-list .business-review-fields {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: start;
}
.business-review-wide {
  grid-column: 1 / -1;
}
.business-review-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.business-review-actions {
  flex-wrap: wrap;
}
.business-review-actions :deep(.el-form-item__label) {
  margin-bottom: 0;
}
.business-step-boundary {
  padding: 6px 10px;
  min-height: 44px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-extra-light);
}
.business-step-boundary > svg {
  color: var(--el-color-success);
}
.business-step-boundary small,
.business-routing-empty {
  color: var(--el-text-color-secondary);
}
.business-routing-empty {
  padding: 8px;
  background: var(--el-fill-color-extra-light);
  border-radius: var(--el-border-radius-base);
}
.business-person {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  width: 100%;
}
.business-person + .business-person {
  margin-top: 6px;
}
.business-person .el-select {
  flex: 1;
  min-width: 110px;
}
.business-section-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: var(--app-section-gap, 8px);
}
.business-explanation {
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
}
.business-graph-scroll {
  max-height: 380px;
  overflow: auto;
}
.business-flow-sequence,
.business-step-summary {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 0;
  margin: 0;
  list-style: none;
}
.business-flow-sequence,
.business-step-summary {
  max-height: 330px;
  overflow: auto;
}
.business-flow-sequence li {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  color: var(--el-text-color-secondary);
}
.business-flow-node,
.business-step-summary li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  overflow-wrap: anywhere;
}
.business-flow-node {
  box-sizing: border-box;
  width: min(100%, 196px);
  min-height: 44px;
  padding: 6px 12px;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-round);
}
.business-flow-node.is-expanded-review {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.business-flow-node > svg,
.business-step-summary svg {
  color: var(--el-color-primary);
}
.business-flow-node > svg {
  box-sizing: content-box;
  padding: 4px;
  border-radius: var(--el-border-radius-circle);
  background: var(--el-fill-color-blank);
}
.business-flow-node[data-kind="START"] > svg,
.business-flow-node[data-kind="END"] > svg {
  color: var(--el-color-success);
  background: var(--el-color-success-light-9);
}
.business-flow-node small {
  display: block;
  color: var(--el-text-color-secondary);
}
.business-flow-facts {
  display: grid;
  grid-template-columns: minmax(0, auto) minmax(0, 1fr);
  gap: 6px 10px;
}
.business-flow-facts dt {
  color: var(--el-text-color-secondary);
}
.business-flow-facts dd {
  margin: 0;
  overflow-wrap: anywhere;
}
@container (max-width: 1050px) {
  .business-configuration {
    grid-template-columns: minmax(0, 1fr) minmax(210px, 28%);
  }
  .business-configuration-nav {
    position: static;
    grid-column: 1 / -1;
  }
  .business-configuration-nav :deep(.el-anchor__list) {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
}
@container (max-width: 680px) {
  .business-configuration {
    --workflow-config-control-height: 44px;
  }
  .business-configuration,
  .business-fields,
  .business-step-list .business-review-fields {
    grid-template-columns: minmax(0, 1fr);
  }
  .business-configuration-preview {
    position: static;
  }
  .business-step-list {
    --el-collapse-header-height: 44px;
  }
  .business-configuration :deep(.el-button) {
    min-height: 44px;
  }
}
</style>
