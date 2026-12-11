<script setup lang="ts">
/** 创建事件编排与工作流绑定分别发布。只显示授权目录中的安全投影，不接受表达式或任意地址。 */
import { computed, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { FloatingError, InfoHint, RecordAuditDetails, VxeColumn, VxeTable, setErrorFeedback } from '@appnexus/ui';
import type { BusinessObjectApi, CreationPlan, CreationRule, Descriptor } from './index';
const props=defineProps<{api:BusinessObjectApi;object:Descriptor;tab:string;summaryVisible?:boolean;errorText:(e:unknown)=>string}>();
const emit=defineEmits<{dirty:[value:boolean]}>();
const {t,locale}=useI18n();
const tr=(key:string)=>t('businessObject.creation.'+key);
const plan=ref<CreationPlan>(),loading=ref(false),error=ref(''),dirty=ref(false);
const type=ref(''),mapping=ref<Record<string,string>>({}),codeSuffix=ref(''),nameSuffix=ref('');
const active=computed(()=>plan.value?.history[0]);
const target=computed(()=>plan.value?.targets.find(item=>item.type===type.value));
const targets=computed(()=>plan.value?.targets??[]);
const rows=computed(()=>Object.entries(target.value?.schema.inputs??{}).map(([key,kind])=>({
  key,kind,required:target.value?.schema.required.includes(key),
  choices:Object.entries(plan.value?.outputs??{}).filter(([field,source])=>
    kind==='PARENT'?field==='code':kind===source||(kind==='TEXT'&&source==='CODE')).map(([field])=>field)
})).sort((a,b)=>Number(b.required)-Number(a.required)||a.key.localeCompare(b.key)));
const valid=computed(()=>!!target.value&&rows.value.length>0&&
  rows.value.every(row=>!mapping.value[row.key]?!row.required:row.choices.includes(mapping.value[row.key]))&&
  /^[A-Za-z0-9._-]{0,16}$/.test(codeSuffix.value)&&(!target.value.schema.distinctCode||!!codeSuffix.value));
const visible=computed(()=>['configuration','governance'].includes(props.tab));
function mark(value=true){dirty.value=value;emit('dirty',value);}
/** 切换目标重置不兼容的旧映射，优先选用同名字段。父级键固定来自上级编码。 */
function choose(){
  mapping.value={};codeSuffix.value='';nameSuffix.value='';
  for(const row of rows.value){
    if(row.kind==='PARENT')mapping.value[row.key]='code';
    else if(row.choices.includes(row.key))mapping.value[row.key]=row.key;
  }
  mark();
}
function apply(snapshot?:CreationRule){
  type.value=snapshot?.target??'';
  mapping.value={...snapshot?.mapping};
  codeSuffix.value=snapshot?.codeSuffix??'';
  nameSuffix.value=snapshot?.nameSuffix??'';
  mark(false);
}
async function read(){
  plan.value=await props.api.creationPlan(props.object.objectType);
  apply(active.value);
}
async function perform(work:()=>Promise<void>){
  if(loading.value)return;
  loading.value=true;error.value='';
  try{await work();}catch(e){await setErrorFeedback(error,props.errorText(e));}finally{loading.value=false;}
}
async function reload(){
  if(dirty.value){
    try{await ElMessageBox.confirm(tr('discard'),t('businessObject.reload'),{type:'warning'});}catch{return;}
  }
  await perform(read);
}
/** 发布只更新下一次创建使用的快照，不从浏览器重放历史记录。 */
function buildRule(enabled=true):CreationRule{
  return {
    revision:active.value?.revision??-1,enabled,target:type.value,
    sourceVersion:props.object.version,targetVersion:target.value?.version??0,
    mapping:Object.fromEntries(rows.value.filter(row=>mapping.value[row.key]).map(row=>[row.key,mapping.value[row.key]])),
    codeSuffix:codeSuffix.value,nameSuffix:nameSuffix.value
  };
}
async function publish(enabled:boolean){
  if(loading.value||!plan.value||(enabled&&!valid.value)||(!enabled&&!active.value?.enabled))return;
  const rule=buildRule(enabled);
  const destination=enabled?type.value:active.value?.target;
  try{await ElMessageBox.confirm(props.object.objectType+' → '+destination+'。 '+tr(enabled?'confirm':'stopHint'),
    tr(enabled?'publish':'stop'),{type:'warning'});}catch{return;}
  await perform(async()=>{
    await props.api.publishCreation(props.object.objectType,rule);
    ElMessage.success(tr(enabled?'published':'stopped'));
    await read();
  });
}
/** 概览与编辑共用一次读取，已有方案和编辑中的映射不得被覆盖。 */
watch(()=>visible.value||props.summaryVisible,value=>{if(value&&!plan.value)void perform(read);},{immediate:true});
/** 统一确认后复用原创建规则发布，回读成功才继续。 */
/** 只向父级提供已保存规则的目标和启停状态。 */
const overview=computed(()=>plan.value?{target:active.value?.target,enabled:active.value?.enabled}:undefined);
defineExpose({overview,error,loading,buildRule,refresh:read,type,mapping,codeSuffix,nameSuffix,valid});
</script>
<template>
  <el-empty v-if="tab==='configuration' && plan && !Object.keys(plan.outputs).length && !plan.history.length && !object.operations.some(op=>op.interaction.capabilities.length)" :description="t('businessObject.runtime.unsupported')"/>
  <el-card shadow="never" v-if="visible && (error || loading || plan?.history.length || Object.keys(plan?.outputs??{}).length)" class="detail-section detail-profile-form creation-plan" v-loading="loading">
    <template #header>
      <div class="detail-section-heading creation-actions">
        <h2>{{tr('title')}} <InfoHint v-if="plan && tab==='configuration'" :content="tr('boundary')" /></h2>
        <el-tag :type="active?.enabled?'success':'info'">{{active?.enabled?tr('enabled')+' · '+active.target:tr('disabled')}}</el-tag>
        <el-tag v-if="dirty" type="warning">{{tr('draft')}}</el-tag>
        <el-button v-operation="'BusinessObject.creationPlan'" :disabled="loading" @click="reload">{{t('businessObject.reload')}}</el-button>
      </div>
    </template>
    <div class="detail-profile-form">
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false"/>
      <template v-if="plan && tab==='configuration'">
        <el-steps align-center :active="target?2:0">
          <el-step :title="tr('event')" :description="object.objectType+'.create'"/>
          <el-step :title="tr('mapping')" :description="String(rows.filter(r=>mapping[r.key]).length)+' / '+rows.length"/>
          <el-step :title="tr('target')" :description="type?type+'.create':'—'"/>
        </el-steps>

        <el-form class="business-border-label-form" label-position="top" :disabled="loading">
          <el-form-item :label="tr('target')">
            <el-select v-model="type" filterable :placeholder="tr('choose')" @change="choose">
              <el-option v-for="item in targets" :key="item.type" :value="item.type"
                :label="(locale.startsWith('zh')?item.nameZh:item.nameEn)+' · '+item.type+'.create v'+item.version"/>
            </el-select>
          </el-form-item>
          <el-alert v-if="!targets.length" :title="tr('noTargets')" type="warning" :closable="false"/>
          <template v-if="target">
            <VxeTable size="small" border="inner" :data="rows">
              <VxeColumn :title="tr('source')" min-width="190">
                <template #default="{row}">
                  <el-select v-model="mapping[row.key]" :disabled="row.kind==='PARENT'" :clearable="!row.required" :aria-label="row.key" @change="mark()">
                    <el-option v-for="f in row.choices" :key="f" :value="f" :label="f+' · '+plan.outputs[f]"/>
                  </el-select>
                </template>
              </VxeColumn>
              <VxeColumn :title="tr('destination')" min-width="160">
                <template #default="{row}">→ {{row.key}} {{row.required?'*':''}}</template>
              </VxeColumn>
              <VxeColumn field="kind" :title="t('businessObject.fieldType')" min-width="110"/>
            </VxeTable>
            <div class="detail-field-grid">
              <el-form-item :label="tr('codeSuffix')" :required="target.schema.distinctCode">
                <el-input v-model="codeSuffix" maxlength="16" @input="mark()"/>
              </el-form-item>
              <el-form-item :label="tr('nameSuffix')"><el-input v-model="nameSuffix" maxlength="40" @input="mark()"/></el-form-item>
            </div>
            <p v-if="!valid">{{tr('invalid')}}</p>
          </template>
        </el-form>
        <div class="creation-actions">
          <el-button v-if="active?.enabled" v-operation="'BusinessObject.publishCreation'" type="danger" plain :disabled="loading" @click="publish(false)">{{tr('stop')}}</el-button>
          <el-button v-operation="'BusinessObject.publishCreation'" :disabled="!valid||loading||(!dirty&&active?.enabled)" type="primary" @click="publish(true)">{{tr('publish')}}</el-button>
        </div>
      </template>
      <el-collapse v-if="plan?.history.length">
        <el-collapse-item v-for="item in plan.history" :name="item.revision" :key="item.revision"
          :title="'r'+item.revision+' · '+(item.enabled?tr('enabled'):tr('disabled'))+' · '+item.target+'.create'">
          <p v-for="(source,field) in item.mapping" :key="field">{{source}} → {{field}} {{field==='code'?item.codeSuffix:field==='name'?item.nameSuffix:''}}</p>
          <RecordAuditDetails :audit="item"/>
        </el-collapse-item>
      </el-collapse>
    </div>
  </el-card>
</template>
<style scoped>
.creation-actions{display:flex;flex-wrap:wrap;align-items:center;gap:var(--app-section-gap)}
</style>
