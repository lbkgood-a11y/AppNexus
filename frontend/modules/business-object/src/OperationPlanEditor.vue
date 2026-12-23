<script setup lang="ts">
/** 多目标操作编排独立发布。分支只提交受控字段、运算符及操作编码，不传任意记录标识。 */
import {operationImpact} from './operationImpact';
import { computed, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { useI18n } from 'vue-i18n';
import { FloatingError, InfoHint, localizedText, RecordAuditDetails, VxeTable, VxeColumn, setErrorFeedback } from '@appnexus/ui';
import type { ActionBranch, BusinessObjectApi, Descriptor, OperationPlans, OperationTrace } from './index';
const props=defineProps<{object:Descriptor;api:BusinessObjectApi;tab:string;errorText:(error:unknown)=>string}>();
const emit=defineEmits<{dirty:[value:boolean];available:[supported:boolean,targets:number]}>();
const {t,te,locale}=useI18n();
const tr=(key:string)=>t('businessObject.parallel.'+key);
const data=ref<OperationPlans>(),busy=ref(false),error=ref(''),trigger=ref('create'),selected=ref(0);
const drafts=ref<Record<string,ActionBranch[]>>({});
/** 新接口以执行模式决定分支约束，兼容旧目录的到场标记。 */
const preparation=computed(()=>data.value?.mode?data.value.mode==='PREPARATION':!!data.value?.arrival);
const triggers=computed(()=>data.value?.triggers??(preparation.value?['arrival']:['create','update','setStatus']));
const available=computed(()=>data.value?.targets?.filter(t=>!preparation.value||!branches.value.some(b=>b.target===t.type))??[]);
const published=computed(()=>data.value?.plans?.find(p=>p.snapshot.trigger===trigger.value));
const branches=computed(()=>drafts.value[trigger.value]??[]);
const branch=computed(()=>branches.value[selected.value]);
const stages=computed(()=>[...new Set(branches.value.map(b=>b.stage))].sort((a,b)=>a-b));
const trace=ref(''),nodes=ref<OperationTrace[]>([]),lookupTrace=ref('');
/** 输入仅作为追踪索引，后端仍按可信租户、来源对象与目标权限逐项过滤。 */
const validTrace=computed(()=>/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(lookupTrace.value));
const lineage=computed(()=>new Map(nodes.value.map((node,i)=>[node.eventId,i+1])));
/** 重新读取时不沿用此前的可见节点，拒绝响应不能留下旧内容。 */
async function inspect(id:string){
  await run(async()=>{
    nodes.value=[];trace.value=id;
    nodes.value=await props.api.traceOperations(props.object.objectType,id);
  });
}
const output=computed(()=>data.value?.outputs??{});
const target=computed(()=>data.value?.targets?.find(item=>item.type===branch.value?.target));
const visible=computed(()=>['configuration','governance'].includes(props.tab));
/** 优先展示提供方声明的名称，旧服务端仍使用原国际化操作标签。 */
function operationLabel(code:string){
  const node=target.value?.nodes?.find(item=>item.action===code);
  return node?localizedText(locale.value,node.nameZh,node.nameEn):tr(code);
}
const dirty=computed(()=>triggers.value.some(k=>JSON.stringify(drafts.value[k]??[])!==JSON.stringify(
  data.value?.plans?.find(row=>row.snapshot.trigger===k)?.snapshot.branches??[])));
watch(dirty,v=>emit('dirty',v));
function operators(field:string){
  const type=output.value[field];
  return type==='TONNES'?['EQ','NE','GT','GE','LT','LE']:type==='BOOLEAN'?['EQ','NE']:['EQ','NE','STARTS_WITH'];
}
function condition(b:ActionBranch){
  return ['ALWAYS','ELSE'].includes(b.operator)?tr(b.operator):[b.field,tr(b.operator),b.expected].join(' ');
}
/** 默认分支不带字段，只有其他分支均未命中才参与调度。 */
function chooseCondition(key:string){
  const b=branch.value;
  b.field=key.startsWith('__')?'':key;
  b.operator=key==='__else'?'ELSE':key==='__always'?'ALWAYS':'EQ';
  b.expected='';
}
function selectTarget(b:ActionBranch){
  const dest=data.value?.targets.find(item=>item.type===b.target);
  b.targetVersion=dest?.version??0;
  b.action=dest?.actions.includes('create')?'create':dest?.actions[0]??'';
  resetInputs(b);
}
/** 操作变化后清空不兼容字段，尤其不能把创建主键映射带入更新。 */
function resetInputs(b:ActionBranch){
  b.compensate=false;
  const dest=data.value?.targets.find(item=>item.type===b.target);
  b.mapping={};b.codeSuffix='';b.nameSuffix='';
  if(!dest)return;
  if(preparation.value){
    b.mapping={...dest.defaultMapping};
    return;
  }
  if(b.action==='setStatus'){b.mapping.enabled='enabled';return;}
  if(b.action==='update'){
    const keys=Object.keys(dest.updateInputs??{name:'TEXT'});
    const first=keys.find(k=>k==='name'&&output.value[k]==='TEXT')??keys.find(k=>output.value[k]===dest.updateInputs?.[k]);
    if(first)b.mapping[first]=first;
    return;
  }
  for(const [field,kind] of Object.entries(dest.schema.inputs)){
    if(kind==='PARENT')b.mapping[field]='code';
    else if(output.value[field]===kind)b.mapping[field]=field;
  }
}
function addBranch(destination?:string){
  const list=drafts.value[trigger.value];
  if(!list||list.length>=(data.value?.maxBranches??8)||!available.value.length)return;
  if(destination&&!available.value.some(t=>t.type===destination))return;
  let i=1;
  while(list.some(row=>row.slot==='branch'+i))i++;
  const b:ActionBranch={stage:branch.value?.stage??1,compensate:false,slot:'branch'+i,field:'',operator:'ALWAYS',expected:'',target:destination??available.value[0]?.type??'',
    targetVersion:0,action:'create',mapping:{},codeSuffix:'',nameSuffix:''};
  selectTarget(b);
  list.push(b);selected.value=list.length-1;
}
function removeBranch(){
  branches.value.splice(selected.value,1);
  selected.value=Math.max(0,selected.value-1);
}
function options(b:ActionBranch){
  const dest=data.value?.targets?.find(item=>item.type===b.target);
  if(!dest)return [];
  const inputs:Record<string,string>=(preparation.value||b.action==='create')?dest.schema.inputs:
    b.action==='update'?(dest.updateInputs??{name:'TEXT',capacity:'TONNES',remarks:'TEXT'}):{enabled:'BOOLEAN'};
  return Object.entries(inputs).map(([key,kind])=>({
    key,kind,required:(preparation.value||b.action==='create')?dest.schema.required.includes(key):b.action==='setStatus',
    choices:kind==='PARENT'?['code']:kind==='BOOLEAN'?['enabled','true','false']:
      Object.keys(output.value).filter(k=>output.value[k]===kind||(kind==='TEXT'&&output.value[k]==='CODE'))
  }));
}
const invalid=computed(()=>validate(branches.value));
/** 逐触发器独立校验，不能以当前标签的有效性替代其他草稿。 */
function validate(list:ActionBranch[]){
  if(preparation.value&&new Set(list.map(b=>b.target)).size!==list.length)return tr('duplicateTask');
  const levels=[...new Set(list.map(b=>b.stage))].sort((a,b)=>a-b);
  const slots=new Set<string>(),codes=new Set<string>();
  const fallback=new Set<number>();
  if(levels.some((n,index)=>n!==index+1))return tr('gap');
  for(const b of list){
    const dest=data.value?.targets.find(x=>x.type===b.target);
    if(!dest||!dest.actions.includes(b.action)||dest.version!==b.targetVersion)return tr('selectTarget');
    if(!/^[a-z][a-z0-9_]{0,31}$/.test(b.slot)||slots.has(b.slot))return tr('invalidSlot');
    slots.add(b.slot);
    if(b.operator==='ELSE'&&fallback.has(b.stage))return tr('invalidElse');
    if(b.operator==='ELSE')fallback.add(b.stage);
    if(!['ALWAYS','ELSE'].includes(b.operator)&&(!b.field||!b.expected.trim()||
      (output.value[b.field]==='TONNES'&&!/^[0-9]{1,18}([.][0-9]{1,6})?$/.test(b.expected))))return tr('invalidCondition');
    if(b.action==='create'){
      const code=b.target+'#'+b.codeSuffix.toLowerCase();
      if(codes.has(code)||!/^[A-Za-z0-9._-]{0,16}$/.test(b.codeSuffix)||dest.schema.distinctCode&&!b.codeSuffix)return tr('invalidCode');
      codes.add(code);
    }
    if(!Object.values(b.mapping).some(Boolean)||options(b).some(row=>row.required&&!b.mapping[row.key]))return tr('invalidMapping');
  }
  return '';
}
async function run(action:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await action();}catch(e){await setErrorFeedback(error,props.errorText(e));}finally{busy.value=false;}
}
/** 未发布的其他操作不能随当前操作发布被覆盖。 */
async function load(all:boolean){
  nodes.value=[];trace.value='';
  const response=await props.api.operationPlans(props.object.objectType);
  if(!all&&data.value?.supported){
    const remaining=data.value.plans.filter(x=>x.snapshot.trigger!==trigger.value);
    response.plans=[...remaining,...response.plans.filter(x=>x.snapshot.trigger===trigger.value)];
  }
  data.value=response;
  emit('available',response.supported,response.targets?.length??0);
  if(!response.supported)return;
  if(!triggers.value.includes(trigger.value))trigger.value=triggers.value[0]??"";
  for(const key of triggers.value)if(all||key===trigger.value){
    const rows=response.plans.find(p=>p.snapshot.trigger===key)?.snapshot.branches??[];
    drafts.value[key]=rows.map(b=>({...b,mapping:{...b.mapping}}));
  }
  selected.value=0;
}
async function reload(){
  if(dirty.value)try{await ElMessageBox.confirm(tr('discard'),tr('title'),{type:'warning'});}catch{return;}
  await run(()=>load(true));
}
async function publish(enabled:boolean){
  if(busy.value)return;
  if(enabled&&(!branches.value.length||invalid.value))return;
  try{await ElMessageBox.confirm(tr(enabled?'confirm':'stopHint'),tr('title'),{type:'warning'});}catch{return;}
  await run(async()=>{
    await props.api.publishOperations(props.object.objectType,{
      trigger:trigger.value,revision:published.value?.snapshot.revision??-1,sourceVersion:props.object.version,
      enabled,branches:enabled?branches.value.map(b=>({...b,mapping:Object.fromEntries(Object.entries(b.mapping).filter(([,v])=>!!v))})):[]
    });
    ElMessage.success(tr('saved'));await load(false);
  });
}
watch(()=>props.tab,v=>{if((v==='declaration'||visible.value)&&!data.value)void run(()=>load(true));},{immediate:true});
/** 画布只接受目录内目标，统一发布复用原版本及校验。 */
const pending=computed(()=>triggers.value.filter(k=>JSON.stringify(drafts.value[k]??[])!==JSON.stringify(data.value?.plans?.find(row=>row.snapshot.trigger===k)?.snapshot.branches??[])));
/** 画布使用完整目标目录，已选择的目标不能因候选过滤而丢失名称。 */
const nodeNames=computed(()=>Object.fromEntries((data.value?.targets??[]).map(item=>[item.type,
  preparation.value&&te('businessObject.journey.'+item.type)?t('businessObject.journey.'+item.type):
  localizedText(locale.value,item.nameZh,item.nameEn)])));
const impact=computed(()=>operationImpact(props.object.version,data.value));
/** 仅投影服务端方案摘要，未发布分支由 pending 单独展示。 */
const overview=computed(()=>data.value?.plans?.map(({snapshot})=>({trigger:snapshot.trigger,enabled:snapshot.enabled,count:snapshot.branches.length})));
defineExpose({overview,supported:computed(()=>data.value?.supported),error,pending,busy,impact,inspect,targets:available,nodeNames,preparation,
  connect(type:string){if(!busy.value&&data.value?.targets.some(x=>x.type===type))addBranch(type);},
  allValid:computed(()=>pending.value.every(k=>drafts.value[k]?.length&&!validate(drafts.value[k]))),
  buildPlans:()=>pending.value.map(k=>({trigger:k,revision:data.value?.plans.find(p=>p.snapshot.trigger===k)?.snapshot.revision??-1,
    sourceVersion:props.object.version,enabled:true,branches:drafts.value[k].map(b=>({...b,mapping:Object.fromEntries(Object.entries(b.mapping).filter(([,v])=>!!v))}))})),
  refresh:()=>load(true),branches,trigger,invalid,selected,selectBranch(index:number){
  if(branches.value[index])selected.value=index;
}});
</script>
<template>
  <el-card shadow="never" v-if="visible&&(data?.supported||error||busy)" v-loading="busy" class="detail-section detail-profile-form operation-plan">
    <template #header>
      <div class="detail-section-heading operation-tools">
        <h2>{{tr('title')}} <InfoHint v-if="data?.supported && tab==='configuration'" :content="tr(preparation?'prepareHint':'boundary')" /></h2>
        <el-tag v-if="dirty" type="warning">{{tr('dirty')}}</el-tag>
        <el-button v-operation="'BusinessObject.operationPlans'" :disabled="busy" @click="reload">{{t('businessObject.refresh')}}</el-button>
      </div>
    </template>
    <div class="detail-profile-form">
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false"/>
      <template v-if="data?.supported && tab==='configuration'">

        <div class="operation-tools">
          <el-radio-group v-model="trigger" :disabled="busy" @change="selected=0">
            <el-radio-button v-for="op in triggers" :key="op" :value="op">{{tr(op)}}</el-radio-button>
          </el-radio-group>
          <el-tag :type="published?.snapshot.enabled?'success':'info'">{{published?.snapshot.enabled?tr('active'):tr('inactive')}} {{published?'r'+published.snapshot.revision:''}}</el-tag>
        </div>
        <div class="operation-root">{{object.objectType}}.{{trigger}}　↓　{{tr('fanout')}}</div>
        <template v-for="stage in stages" :key="stage">
          <div class="operation-tools">
            <el-tag>{{tr('stage')}} {{stage}}</el-tag>
            <small v-if="stage>1">{{tr('join')}}</small>
          </div>
          <div class="operation-branches">
          <template v-for="(b,i) in branches" :key="i">
          <el-button v-if="b.stage===stage" :type="selected===i?'primary':'default'" plain @click="selected=i">
            <span>{{b.slot}} · {{condition(b)}}<br/>↓ {{b.target}}.{{b.action}}</span>
          </el-button>
          </template>
          </div>
        </template>
        <div class="operation-branches">
          <el-button :disabled="branches.length>=(data.maxBranches??8)||!available.length" @click="addBranch()">＋ {{tr('add')}}</el-button>
        </div>
        <el-alert v-if="!data.targets.length" type="warning" :closable="false" :title="t('businessObject.creation.noTargets')"/>
        <el-form v-if="branch" :key="trigger+selected" class="business-border-label-form" label-position="top" :disabled="busy">
          <div class="detail-field-grid">
            <el-form-item v-if="!preparation" :label="tr('stage')">
              <el-radio-group v-model="branch.stage" class="stage-picker">
                <el-radio-button v-for="level in (data.maxStages??4)" :key="level" :value="level">{{level}}</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item v-if="branch.action==='create'&&target?.actions.includes('setStatus')" :label="tr('compensation')">
              <el-switch v-model="branch.compensate" :active-text="tr('undo')" />
            </el-form-item>
          </div>
          <el-alert v-if="branch.compensate" type="warning" :closable="false" :title="tr('undoHint')"/>
          <div class="detail-field-grid">
            <el-form-item :label="tr('slot')"><el-input v-model="branch.slot" maxlength="32"/></el-form-item>
            <el-form-item :label="tr('test')">
              <el-select :model-value="branch.operator==='ELSE'?'__else':branch.field||'__always'" @change="chooseCondition">
                <el-option value="__always" :label="tr('ALWAYS')"/><el-option value="__else" :label="tr('ELSE')"/>
                <el-option v-for="(kind,key) in output" :key="key" :value="key" :label="(preparation?tr(String(key)):key)+' · '+kind"/>
              </el-select>
            </el-form-item>
            <template v-if="branch.field">
              <el-form-item :label="tr('operator')"><el-select v-model="branch.operator"><el-option v-for="op in operators(branch.field)" :key="op" :label="tr(op)" :value="op"/></el-select></el-form-item>
              <el-form-item :label="tr('expected')">
                <el-select v-if="branch.field==='enabled'" v-model="branch.expected"><el-option value="true"/><el-option value="false"/></el-select>
                <el-input v-else v-model="branch.expected" maxlength="100"/>
              </el-form-item>
            </template>
            <el-form-item :label="tr('target')">
              <el-select v-model="branch.target" @change="selectTarget(branch)">
                <el-option v-for="item in data.targets" :key="item.type" :disabled="preparation&&branches.some(b=>b!==branch&&b.target===item.type)" :value="item.type" :label="locale.startsWith('zh')?item.nameZh:item.nameEn"/>
              </el-select>
            </el-form-item>
            <el-form-item :label="tr('action')">
              <template #label>
                {{tr('action')}}
                <InfoHint v-if="preparation && target?.runtimeOperation" :content="t('businessObject.parallel.executionAccess',{operation:target.runtimeOperation})" />
                <InfoHint v-else-if="!preparation && branch.action!=='create'" :content="tr('linked')" />
              </template>
              <el-select v-model="branch.action" @change="resetInputs(branch)"><el-option v-for="op in target?.actions" :key="op" :value="op" :label="operationLabel(op)"/></el-select>
            </el-form-item>
          </div>
          <VxeTable :data="options(branch)" border="inner" size="small">
            <VxeColumn :title="tr('from')" min-width="165"><template #default="{row}">
              <el-select v-model="branch.mapping[row.key]" :aria-label="row.key" :disabled="row.kind==='PARENT'" :clearable="!row.required">
                <el-option v-for="f in row.choices" :key="f" :value="f" :label="preparation?tr(f):f"/>
              </el-select>
            </template></VxeColumn>
            <VxeColumn :title="tr('to')" min-width="150"><template #default="{row}">→ {{preparation?tr(row.key):row.key}}{{row.required?' *':''}}</template></VxeColumn>
            <VxeColumn field="kind" :title="t('businessObject.fieldType')" min-width="110"/>
          </VxeTable>
          <div v-if="branch.action==='create'" class="detail-field-grid">
            <el-form-item :label="t('businessObject.creation.codeSuffix')"><el-input v-model="branch.codeSuffix" maxlength="16"/></el-form-item>
            <el-form-item :label="t('businessObject.creation.nameSuffix')"><el-input v-model="branch.nameSuffix" maxlength="40"/></el-form-item>
          </div>
          <el-button type="danger" link @click="removeBranch">{{tr('remove')}}</el-button>
        </el-form>
        <el-alert v-if="invalid" type="warning" :closable="false" :title="invalid"/>
        <div class="operation-tools">
          <el-button v-if="published?.snapshot.enabled" v-operation="'BusinessObject.publishOperations'" :disabled="busy" @click="publish(false)">{{tr('stop')}}</el-button>
          <el-button v-operation="'BusinessObject.publishOperations'" :disabled="busy||!!invalid||!branches.length" type="primary" @click="publish(true)">{{tr('publish')}}</el-button>
        </div>
        <RecordAuditDetails v-if="published" :audit="published"/>
      </template>
      <div v-if="data?.supported && tab==='governance'" class="operation-tools">
        <el-input v-model.trim="lookupTrace" maxlength="36" clearable :placeholder="t('businessObject.relation.traceId')"/>
        <el-button v-operation="'BusinessObject.traceOperations'" :disabled="busy||!validTrace" @click="inspect(lookupTrace)">
          {{tr('trace')}}
        </el-button>
      </div>
      <VxeTable v-if="data?.supported && tab==='governance'" :data="data.runs" size="small" border="inner">
        <VxeColumn type="expand"><template #content="{row}"><RecordAuditDetails :audit="row"/></template></VxeColumn>
        <VxeColumn :title="tr('trace')" min-width="135">
          <template #default="{row}">
            <el-button v-if="row.traceId" link type="primary" v-operation="'BusinessObject.traceOperations'" @click="inspect(row.traceId)">{{tr('trace')}}</el-button>
            <span v-else>—</span>
          </template>
        </VxeColumn>
        <VxeColumn v-for="k in ['sourceOp','branchKey','targetType','targetOp','resultCode','attempts','eventId','revision']" :key="k" :field="k" :title="tr(k)" min-width="135"/>
      </VxeTable>
      <template v-if="tab==='governance'&&trace">
        <div class="operation-tools">
          <strong>{{tr('trace')}} · {{trace}}</strong>
          <el-button v-operation="'BusinessObject.traceOperations'" @click="inspect(trace)">{{t('businessObject.refresh')}}</el-button>
        </div>
        <el-empty v-if="!nodes.length&&!busy" :description="tr('noTrace')"/>
        <el-timeline>
          <el-timeline-item v-for="(node,i) in nodes" :key="node.eventId" :timestamp="node.createdAt"
            :type="['SUCCESS','COMPENSATED'].includes(node.resultCode)?'success':'warning'">
            <strong>#{{i+1}} · {{node.sourceType}}.{{node.sourceOp}} → {{node.targetType}}.{{node.targetOp}}</strong>
            <div class="operation-tools">
              <el-tag>{{node.stageNo?tr('stage')+' '+node.stageNo:tr('compensation')}}</el-tag>
              <span>{{node.branchKey}} · {{node.resultCode}} · r{{node.revision}}</span>
              <span v-if="node.parentEvent">{{tr('parent')}} #{{lineage.get(node.parentEvent)??'—'}}</span>
            </div>
            <p>{{tr('batch')}} {{node.batchId}} · {{node.batchState}} · {{tr('pending')}} {{node.remaining}}</p>
            <p>{{tr('eventId')}} {{node.eventId}} · {{tr('attempts')}} {{node.attempts}} · {{node.failureCode||'—'}}</p>
            <el-descriptions v-if="node.receipts?.length" :column="1" border :title="t('businessObject.relation.receipts')">
              <el-descriptions-item v-for="(receipt,index) in node.receipts" :key="index"
                :label="t('businessObject.relation.'+receipt.service)">
                {{receipt.consumer??''}} {{receipt.state}}
                <span v-if="receipt.attempts!==undefined"> · {{tr('attempts')}} {{receipt.attempts}}</span>
              </el-descriptions-item>
            </el-descriptions>
            <el-collapse v-if="node.history.length">
              <el-collapse-item :title="tr('attemptHistory')" :name="node.eventId">
                <p v-for="attempt in node.history" :key="attempt.attemptNo">
                  #{{attempt.attemptNo}} · {{attempt.startedAt}} → {{attempt.outcome==='PROCESSING'?'…':attempt.finishedAt}}
                  · {{attempt.outcome}} {{attempt.failureCode}}
                </p>
                <RecordAuditDetails :audit="node"/>
              </el-collapse-item>
            </el-collapse>
          </el-timeline-item>
        </el-timeline>
      </template>
    </div>
  </el-card>
</template>
<style scoped>
.operation-tools{display:flex;flex-wrap:wrap;gap:var(--app-section-gap);align-items:center}
.operation-root{text-align:center;background:var(--el-fill-color-light);padding:var(--app-content-padding);overflow-wrap:anywhere}
.operation-branches{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:var(--app-section-gap)}
.operation-branches .el-button{height:auto;white-space:normal;margin:0;overflow-wrap:anywhere;line-height:var(--el-font-line-height-primary)}
</style>
