<script setup lang="ts">
/** 已接入的租户扩展、原单属性与协作执行独立于设计提案。平台目录不挂载此组件。 */
import { computed, onMounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { ElMessage, ElMessageBox } from 'element-plus';
import { FloatingError, InfoHint, RecordAuditDetails, VxeColumn, VxeTable, setErrorFeedback } from '@appnexus/ui';
import type { BusinessObjectApi } from './index';
const props=defineProps<{api:BusinessObjectApi;type:string;tab:string;errorText:(e:unknown)=>string}>();
const emit=defineEmits<{available:[target:string]}>();
const noticeNumber=ref(''),selectedNumber=ref('');
const notices=ref<Awaited<ReturnType<BusinessObjectApi['noticeOptions']>>>([]);
let generation=0;
const { t }=useI18n();
const text=(key:string)=>t('businessObject.runtime.'+key);
const data=ref<Awaited<ReturnType<BusinessObjectApi['studio']>>>();
const record=ref<Awaited<ReturnType<BusinessObjectApi['recordOptions']>>>();
const busy=ref(false),error=ref(''),key=ref(''),label=ref(''),kind=ref('TEXT');
const source=ref(''),attribute=ref(''),value=ref(''),template=ref(''),identity=ref(''),identifier=ref('');
const request=ref(''),result=ref('');
const link=computed(()=>data.value?.definitions.find(f=>f.fieldKey==='_link'));
const fields=computed(()=>data.value?.definitions.filter(f=>f.fieldKey!=='_link')??[]);
const current=computed(()=>record.value?.values.find(v=>v.fieldKey===attribute.value));
const mode=ref('OFF'),trigger=ref('');
const dates=computed(()=>fields.value.filter(f=>f.fieldType==='DATE'));
const activeTrigger=computed(()=>link.value?.fieldType==='AUTO'?link.value.label.split('#')[0].split('|')[1]:'');
/** 旧版仅有车次登记端口，保留其历史槽位；新版以提供方声明顺序解析快照。 */
const mappedKeys=computed(()=>data.value?.mappingKeys??['templateId','identity']);
const mapping=ref<Record<string,string>>({});
const savedMapping=computed<Record<string,string>>(()=>{
  const parts=link.value?.label.split('#')??[];
  return Object.fromEntries(mappedKeys.value.map((field,index)=>[field,parts[index+1]??'']));
});
/** 仅展示前端已有适配器的查询入口，不将声明解析为任意请求地址。 */
const noticeLookup=computed(()=>data.value?.lookupOperation===undefined
  ?data.value?.target==='BulkInboundTask.create_from_notice'
  :data.value.lookupOperation==='BulkWarehouseStockBalance.list_inbound_notices');
const textFields=computed(()=>fields.value.filter(f=>f.fieldType==='TEXT'));
/** 只发送映射键。业务记录的值由服务端按当前授权重读。 */
function buildLink(){
 return {fieldKey:'_link',label:mode.value==='AUTO'?trigger.value:'',fieldType:mode.value,revision:link.value?.revision??-1,
   mapping:mode.value==='OFF'?{}:Object.fromEntries(Object.entries(mapping.value).filter(([,v])=>!!v))};
}
const automatic=computed(()=>!!attribute.value&&activeTrigger.value===attribute.value);
const restriction=computed(()=>record.value?.restrictions[attribute.value]);
const arrivalReady=computed(()=>record.value?.options.creatable&&template.value&&identity.value&&
  (identity.value==='OTHER'||identifier.value.trim()));
/** 离开运行区即丢弃原单投影，返回后必须重新授权读取。 */
watch(()=>props.tab,()=>{
  generation++;clearRecord();source.value='';noticeNumber.value='';selectedNumber.value='';notices.value=[];
});
/** 禁止隐式重试，网络异常时保留原请求键供同一输入重试。 */
async function run(action:()=>Promise<void>){
  if(busy.value)return;
  busy.value=true;error.value='';
  try{await action();}catch(e){await setErrorFeedback(error,props.errorText(e));}finally{busy.value=false;}
}
async function reload(){
  data.value=await props.api.studio(props.type);
  emit('available',data.value.target);
  mode.value=link.value?.fieldType??'OFF';
  trigger.value=activeTrigger.value??'';mapping.value={...savedMapping.value};
}
function clearRecord(){
  record.value=undefined;attribute.value='';value.value='';result.value='';
  identifier.value='';template.value='';identity.value='';request.value='';
}
async function read(){
  const currentGeneration=generation;
  clearRecord();
  const response=await props.api.recordOptions(props.type,source.value);
  if(currentGeneration===generation){
    record.value=response;
    const lookup=(key:string)=>response.values.find(v=>v.fieldKey===key)?.fieldValue??'';
    template.value=lookup(savedMapping.value.templateId);
    identity.value=lookup(savedMapping.value.identity);
  }
}
/** 单号只是检索条件。候选读取不能替代到场登记的独立授权，不自动选择或提交业务操作。 */
async function searchNotices(){
  const currentGeneration=generation;
  clearRecord();source.value='';selectedNumber.value='';notices.value=[];
  const rows=await props.api.noticeOptions(noticeNumber.value.trim());
  if(currentGeneration!==generation)return;
  notices.value=rows;
  if(!rows.length)ElMessage.info(text('noNotice'));
  const exact=rows.filter(row=>row.documentNo===noticeNumber.value.trim());
  if(exact.length===1)chooseNotice(exact[0].noticeId);
}
function chooseNotice(id:string){
  clearRecord();source.value=id;
  selectedNumber.value=notices.value.find(row=>row.noticeId===id)?.documentNo??'';
}
/** 定义不可覆盖，开关修改必须带读取的修订号。 */
async function configure(toggle:boolean){
  const input=toggle?buildLink():
    {fieldKey:key.value.trim(),label:label.value.trim(),fieldType:kind.value,revision:-1};
  if(toggle){
    try{await ElMessageBox.confirm(text('applyHint'),text('apply'),{type:'warning'});}catch{return;}
  }
  await run(async()=>{
    await props.api.configureStudio(props.type,input);
    if(!toggle){key.value='';label.value='';}else clearRecord();
    ElMessage.success(t('businessObject.saved'));await reload();
  });
}
async function saveValue(){
  if(restriction.value||busy.value)return;
  const auto=automatic.value;
  if(auto){
    if(!arrivalReady.value||current.value)return;
    try{await ElMessageBox.confirm(text('confirm')+' '+(selectedNumber.value||source.value),text('autoSave'),{type:'warning'});}catch{return;}
  }
  await run(async()=>{
    if(auto)request.value ||= crypto.randomUUID();
    const extra=auto?{linkRevision:link.value?.revision,arrival:{requestId:request.value,templateId:template.value,
      identity:identity.value,identifier:identity.value==='OTHER'?'':identifier.value}}:{};
    const response=await props.api.saveAttribute(props.type,source.value,{fieldKey:attribute.value,value:value.value,revision:current.value?.revision??-1,...extra});
    ElMessage.success(t('businessObject.saved'));
    if(response.taskId){clearRecord();result.value=response.taskId;await reload();}
    else await read();
  });
}
/** 明确确认真实到场，审批通过不代替现场输入。成功后关闭执行入口，下一车需重读原单。 */
async function execute(){
  if(!link.value||!record.value?.options.creatable||busy.value)return;
  const revision=link.value.revision;
  try{await ElMessageBox.confirm(text('confirm')+' '+(selectedNumber.value||source.value),text('execute'),{type:'warning'});}catch{return;}
  await run(async()=>{
    request.value ||= crypto.randomUUID();
    try{
      const task=await props.api.runLink(props.type,source.value,{revision,command:{requestId:request.value,
        templateId:template.value,identity:identity.value,identifier:identity.value==='OTHER'?'':identifier.value}});
      clearRecord();result.value=task;
    }finally{await reload();}
  });
}
onMounted(()=>run(reload));
/** 不向画布投影通知标识、车辆身份或业务字段值。 */
const changed=computed(()=>!!data.value?.target&&(mode.value!==(link.value?.fieldType??'OFF')||mode.value!=='OFF'&&mappedKeys.value.some(k=>mapping.value[k]!==savedMapping.value[k])||(mode.value==='AUTO'&&trigger.value!==activeTrigger.value)));
/** 连接只建立手动草稿，自动执行必须显式选择日期字段。 */
/** 概览只读取已登记字段名称和已保存的联动模式，不外传运行明细。 */
const overview=computed(()=>data.value?{fields:fields.value.map(f=>f.label),target:data.value.target,mode:link.value?.fieldType??'OFF'}:undefined);
defineExpose({overview,error,mode,trigger,changed,busy,prerequisites:computed(()=>data.value?.prerequisiteOutcomes??{}),connect(){if(data.value?.target&&mode.value==='OFF')mode.value='ON';},
 buildLink,refresh:async()=>{clearRecord();await reload();}});
</script>
<template>
  <el-card shadow="never" v-show="['model','dataAccess','governance'].includes(tab)||(tab==='configuration'&&!!(data?.target||error))" class="detail-section detail-profile-form studio-runtime" v-loading="busy">
    <template #header>
      <div class="detail-section-heading runtime-actions">
        <h2>{{text(tab==='governance'?'logs':tab==='configuration'?'link':'fields')}} <InfoHint v-if="data && (tab==='dataAccess' || tab==='model')" :content="text(tab==='dataAccess'?'policy':'boundary')" /></h2>
        <el-button v-operation="'BusinessObject.studio'" :disabled="busy" @click="clearRecord();run(reload)">{{t('businessObject.refresh')}}</el-button>
      </div>
    </template>
    <div class="detail-profile-form">
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false"/>
      <template v-if="data && tab==='dataAccess'">

        <VxeTable :data="fields" border="inner" size="small">
          <VxeColumn :title="t('businessObject.studio.resource')" min-width="180"><template #default>extension.{{ type }}</template></VxeColumn>
          <VxeColumn field="fieldKey" :title="t('businessObject.field')" min-width="140"/>
          <VxeColumn field="label" :title="t('businessObject.name')" min-width="140"/>
        </VxeTable>
      </template>
      <template v-if="data && tab==='model'">
        <el-form inline :disabled="busy">
          <el-form-item :label="text('key')"><el-input v-model="key" maxlength="64" placeholder="ext_count"/></el-form-item>
          <el-form-item :label="t('businessObject.name')"><el-input v-model="label" maxlength="100"/></el-form-item>
          <el-form-item :label="t('businessObject.fieldType')"><el-select v-model="kind" class="runtime-select"><el-option v-for="k in ['TEXT','NUMBER','DATE']" :key="k" :value="k" :label="k"/></el-select></el-form-item>
          <el-form-item><el-button v-operation="'BusinessObject.configureStudio'" :disabled="!/^ext_[a-z][a-z0-9_]{0,59}$/.test(key)||!label.trim()" @click="configure(false)">{{text('add')}}</el-button></el-form-item>
        </el-form>

        <el-collapse>
          <el-collapse-item v-for="f in fields" :key="f.fieldKey" :title="f.label+' · '+f.fieldKey+' · '+f.fieldType" :name="f.fieldKey">
            <RecordAuditDetails :audit="f"/>
          </el-collapse-item>
        </el-collapse>
      </template>
      <template v-if="data && tab==='configuration'">
        <el-empty v-if="!data.target" :description="text('unsupported')"/>
        <template v-else>
          <el-steps :active="mode==='OFF'?0:3" align-center finish-status="success">
            <el-step :title="text('approved')" />
            <el-step :title="text('confirmArrival')" :description="mode==='AUTO'?trigger:''"/>
            <el-step :title="text('task')"/>
          </el-steps>
          <el-form class="business-border-label-form" label-position="top" :disabled="busy">
            <el-form-item :label="text('triggerMode')">
              <el-radio-group v-model="mode">
                <el-radio-button v-for="m in ['OFF','ON','AUTO']" :key="m" :value="m">{{text(m)}}</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item v-if="mode==='AUTO'" :label="text('event')">
              <template #label>{{text('event')}} <InfoHint :content="text('autoHint')" /></template>
              <el-select v-model="trigger" :placeholder="text('dateHint')">
                <el-option v-for="f in dates" :key="f.fieldKey" :value="f.fieldKey" :label="f.label+' · '+f.fieldKey"/>
              </el-select>
            </el-form-item>
            <template v-if="mode!=='OFF'">
              <el-divider content-position="left">{{t('businessObject.journey.mapArrival')}}</el-divider>
              <p>{{data.target}} · {{t('businessObject.journey.fixedNotice')}}</p>
              <el-form-item v-for="k in mappedKeys" :key="k" :label="k==='templateId'||k==='identity'?text(k==='templateId'?'template':'identity')+' · '+k:k">
                <el-select v-model="mapping[k]" clearable :placeholder="t('businessObject.journey.onSiteInput')">
                  <el-option v-for="f in textFields" :key="f.fieldKey" :value="f.fieldKey" :label="f.label+' · '+f.fieldKey"/>
                </el-select>
              </el-form-item>
              <small>{{t('businessObject.journey.mapHelp')}}</small>
            </template>
            <div class="runtime-actions">
              <el-tag>{{text('active')}} · {{text(link?.fieldType??'OFF')}} {{activeTrigger}}</el-tag>
              <el-button v-operation="'BusinessObject.configureStudio'" :disabled="mode==='AUTO'&&!trigger" @click="configure(true)">{{text('apply')}}</el-button>
            </div>
          </el-form>
          <RecordAuditDetails v-if="link" :audit="link"/>
          <el-form class="business-border-label-form" label-position="top" :disabled="busy">
            <el-divider content-position="left">{{text('recordTask')}}</el-divider>
            <template v-if="noticeLookup">
              <el-form-item :label="text('number')">
                <el-input v-model="noticeNumber" clearable maxlength="64" :placeholder="text('numberHint')" @input="chooseNotice('');notices=[]">
                  <template #append><el-button v-operation="'BulkWarehouseStockBalance.list_inbound_notices'" @click="run(searchNotices)">{{text('searchNotice')}}</el-button></template>
                </el-input>
              </el-form-item>
              <el-form-item v-if="notices.length" :label="text('chooseNotice')">
                <el-select :model-value="selectedNumber?source:''" @change="chooseNotice">
                  <el-option v-for="n in notices" :key="n.noticeId" :label="n.documentNo" :value="n.noticeId"/>
                </el-select>
              </el-form-item>
            </template>
            <el-collapse v-if="!selectedNumber"><el-collapse-item :title="text('advancedId')" name="id">
              <el-form-item :label="text('source')"><el-input v-model.trim="source" maxlength="36" @input="clearRecord"/></el-form-item>
            </el-collapse-item></el-collapse>
            <el-button v-operation="'BusinessObject.recordOptions'" :disabled="!source" @click="run(read)">{{text('read')}}</el-button>
            <template v-if="record">
              <template v-if="fields.length">
                <el-form-item :label="text('fields')">
                  <el-select v-model="attribute" @change="value=current?.fieldValue??''">
                    <el-option v-for="f in fields" :key="f.fieldKey" :value="f.fieldKey" :label="f.label+' · '+f.fieldType"/>
                  </el-select>
                </el-form-item>
                <el-tag v-if="restriction" type="warning">{{text(restriction)}}</el-tag>
                <el-form-item v-if="restriction!=='HIDDEN'" :label="text('value')">
                  <el-date-picker v-if="automatic&&!restriction" v-model="value" type="date" value-format="YYYY-MM-DD" :disabled="!!current"/>
                  <el-input v-else v-model="value" :readonly="!!restriction" maxlength="200"/>
                </el-form-item>
                <RecordAuditDetails v-if="current" :audit="current"/>
                <el-button v-if="!automatic&&!restriction" v-operation="'BusinessObject.saveAttribute'" :disabled="!attribute||!value?.trim()" @click="saveValue">{{text('saveValue')}}</el-button>
              </template>
              <template v-if="record.options.creatable && (link?.fieldType==='ON'||(automatic&&!current&&!restriction))">
                <el-form-item :label="text('template')"><el-select v-model="template" :disabled="!!savedMapping.templateId"><el-option v-for="a in record.options.templates" :key="a.id" :value="a.id" :label="a.code+' · v'+a.version"/></el-select></el-form-item>
                <el-form-item :label="text('identity')"><el-select v-model="identity" :disabled="!!savedMapping.identity"><el-option v-for="i in record.options.identities" :key="i" :value="i" :label="text(i)"/></el-select></el-form-item>
                <el-form-item v-if="identity && identity!=='OTHER'" :label="text('identifier')"><el-input v-model="identifier" maxlength="64"/></el-form-item>
                <el-button v-if="automatic" v-operation="'BusinessObject.saveAttribute'" type="primary" :disabled="!arrivalReady||!value" @click="saveValue">{{text('autoSave')}}</el-button>
                <el-button v-else v-operation="'BusinessObject.runLink'" type="primary" :disabled="!arrivalReady" @click="execute">{{text('execute')}}</el-button>
              </template>
            </template>
          </el-form>
          <el-alert v-if="result" type="success" :closable="false" :title="text('created')+' '+result"/>
        </template>
      </template>
      <VxeTable v-if="data && tab==='governance'" :data="data.runs" size="small" border="inner">
        <VxeColumn type="expand"><template #content="{row}"><RecordAuditDetails :audit="row"/></template></VxeColumn>
        <VxeColumn v-for="k in ['createdAt','requestId','targetOperation','revision','resultCode']" :key="k" :field="k" :title="text(k)" min-width="150"/>
      </VxeTable>
    </div>
  </el-card>
</template>
<style scoped>
.runtime-actions{display:flex;gap:var(--app-section-gap);align-items:center;flex-wrap:wrap}
.runtime-select{width:var(--el-component-size-large);min-width:9em}
</style>
