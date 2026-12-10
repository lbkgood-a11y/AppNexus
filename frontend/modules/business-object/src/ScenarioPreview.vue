<script setup lang="ts">
/** 只读沙盘。没有 API、记录标识、身份凭据或发布入口，结果仅留在当前对象的内存中。 */
import { computed, ref, watch } from 'vue';
import {useI18n} from 'vue-i18n';
import {AppIcon} from '@appnexus/icons';
import {bindingMatches,matching,type Journey} from './scenario';
import {declaredOutcomes} from './declaredOutcomes';
const props=defineProps<{journey:Journey;scene:string}>();
const {t,te}=useI18n();
const tr=(key:string)=>t('businessObject.journey.'+key);
const result=ref(''),arrived=ref(false),denied=ref(false),failure=ref(''),operation=ref('');
const values=ref<Record<string,string>>({code:'',name:'',capacity:'',enabled:'true'});
const records=ref<{text:string;warn:boolean}[]>([]);
const j=computed(()=>props.journey);
const choices=computed(()=>j.value.modes.filter(m=>m!=='arrival'||!Object.keys(j.value.prerequisites??{}).length));
const mode=ref('');
const applicable=computed(()=>choices.value.includes(mode.value)?mode.value:choices.value[0]);
const operations=computed(()=>j.value.descriptor.operations.filter(o=>o.interaction.capabilities.length));
const selectedOp=computed(()=>operations.value.find(o=>o.operationCode===operation.value)??operations.value[0]);
/** 回执只能从当前选中操作的声明中选择，切换操作立即清除之前的选择。 */
const outcomes=computed(()=>declaredOutcomes(j.value.descriptor).filter(o=>o.operation===selectedOp.value?.operationId));
/** 仅翻译已有的回执与状态文案，不用显示名称决定执行条件。 */
function outcomeText(code:string){
  const key=code.toLowerCase();
  return te('businessObject.journey.'+key)?tr(key):code;
}
watch([outcomes,()=>j.value.prerequisites],([items,requirements])=>{
  result.value=items.find(item=>requirements?.[item.operation]===item.result)?.result??items[0]?.result??'';
},{immediate:true});
const bindings=computed(()=>j.value.bindings.filter(b=>b.operationCode===selectedOp.value?.operationCode));
const needed=computed(()=>{
  const keys=new Set<string>();
  if(applicable.value==='parallel')for(const b of j.value.branches){
    if(b.field)keys.add(b.field);
    Object.values(b.mapping).forEach(v=>{if(v&&v!=='true'&&v!=='false')keys.add(v);});
  }
  else if(applicable.value==='creation')Object.values(j.value.creationMapping).forEach(v=>{if(v)keys.add(v);});
  else bindings.value.forEach(b=>b.conditions.forEach(c=>keys.add(c.field)));
  return [...keys];
});
function fieldName(key:string){
  const f=j.value.descriptor.fields.find(f=>f.key===key);
  return f?(j.value.zh?f.nameZh:f.nameEn):tr('sample_'+key);
}
watch(()=>props.scene,scene=>{mode.value=scene;failure.value='';},{immediate:true});
watch([values,result,arrived,denied,failure,applicable,selectedOp,()=>JSON.stringify(props.journey)],()=>{records.value=[];},{deep:true});
/** 只做映射演示，永远不把预演值提交给后端。 */
function mapped(mapping:Record<string,string>,code:string,name:string){
  return Object.entries(mapping).filter(([,v])=>!!v).map(([k,v])=>{
    const raw=values.value[v]??v;
    return k+' ← '+raw+(k==='code'?code:k==='name'?name:'');
  }).join(' · ');
}
function preview(){
  records.value=[];
  const add=(text:string,warn=false)=>{records.value.push({text,warn});};
  const d=j.value;
  if(denied.value)return add(tr('denied'),true);
  if(needed.value.some(k=>k!=='capacity'&&!values.value[k]?.trim()))return add(tr('needValues'),true);
  try{
    if(applicable.value==='parallel'){
      if(d.invalid||!d.branches.length)return add(d.invalid||tr('startBranch'),true);
      add(d.name+' · '+tr(d.trigger));
      const undo:string[]=[];
      for(const stage of [...new Set(d.branches.map(b=>b.stage))].sort((a,b)=>a-b)){
        const hit=matching(d.branches.filter(b=>b.stage===stage),values.value);
        if(!hit.length)return add(tr('noMatch'));
        let stopped=false;
        for(const b of hit){
          const fail=b.slot===failure.value;
          const path=tr('level')+' '+stage+' · '+b.slot+' → '+b.target+'.'+b.action;
          add(path+' · '+(fail?tr('fault'):mapped(b.mapping,b.codeSuffix,b.nameSuffix)),fail);
          if(fail)stopped=true;
          else if(b.compensate&&b.action==='create')undo.push(b.slot);
        }
        if(stopped)return add(tr('stopped')+(undo.length?' · '+tr('undo')+' '+undo.join(', '):''),true);
        add(tr('join')+' · '+stage);
      }
      return;
    }
    if(applicable.value==='creation'){
      if(!d.creationValid)return add(tr('chooseTarget'),true);
      add(d.name+' → '+d.synchronous);
      add(mapped(d.creationMapping,d.codeSuffix,d.nameSuffix));return;
    }
    if(applicable.value!=='arrival'){
      const matches=bindings.value.filter(b=>bindingMatches(d.descriptor,b,values.value));
      if(matches.length!==1)return add(matches.length?tr('multiple'):tr('unbound'),true);
      const b=matches[0];
      if(!b.name.trim()||(b.service==='WORKFLOW'&&!b.definitionId)||(b.service==='PRINT'&&!b.sceneCode))return add(tr('unbound'),true);
      add(b.name+' · '+b.service+(b.definitionVersion?' v'+b.definitionVersion:''));
      if(b.service!=='WORKFLOW')return;
      const transition=outcomes.value.find(o=>o.result===result.value);
      if(!transition)return add(tr('unbound'),true);
      add(outcomeText(transition.result)+' → '+outcomeText(transition.state));
      if(d.prerequisites?.[transition.operation]!==transition.result)return;
    }
    if(!d.target||d.arrival==='OFF'||!arrived.value)return add(tr('waiting'));
    if(d.arrival==='AUTO'&&!d.arrivalField)return add(tr('missingDate'),true);
    add(tr('onsite')+' → '+d.target+' · '+tr('subjectToChecks'));
  }catch{add(tr('invalidNumber'),true);}
}
</script>
<template>
  <div class="scenario-preview">
    <el-alert :title="tr('simulationOnly')" type="info" :closable="false"/>
    <div class="sample-grid">
      <el-form label-position="top" @submit.prevent>
        <el-form-item v-if="choices.length>1" :label="tr('scene')">
          <el-select v-model="mode"><el-option v-for="k in choices" :key="k" :value="k" :label="t('businessObject.guide.'+k)"/></el-select>
        </el-form-item>
        <el-form-item v-if="applicable==='binding'||applicable==='workflow'" :label="tr('operations')">
          <el-select :model-value="selectedOp?.operationCode" @change="operation=$event">
            <el-option v-for="op in operations" :key="op.operationCode" :value="op.operationCode" :label="journey.zh?op.nameZh:op.nameEn"/>
          </el-select>
        </el-form-item>
        <el-form-item v-for="key in needed" :key="key" :label="fieldName(key)">
          <el-select v-if="key==='enabled'" v-model="values[key]"><el-option value="true"/><el-option value="false"/></el-select>
          <el-input v-else v-model="values[key]" maxlength="100" :placeholder="tr('example')"/>
        </el-form-item>
        <el-form-item v-if="outcomes.length" :label="tr('outcomes')">
          <el-radio-group v-model="result"><el-radio-button v-for="item in outcomes" :key="item.result" :value="item.result">{{outcomeText(item.result)}}</el-radio-button></el-radio-group>
        </el-form-item>
        <el-form-item v-if="journey.target" :label="tr('onsite')"><el-switch v-model="arrived"/></el-form-item>
        <el-form-item v-if="applicable==='parallel'" :label="tr('failBranch')">
          <el-select v-model="failure" clearable :placeholder="tr('normal')">
            <el-option v-for="b in journey.branches" :key="b.slot" :value="b.slot" :label="b.slot"/>
          </el-select>
        </el-form-item>
        <el-form-item :label="tr('simulateDeny')"><el-switch v-model="denied"/></el-form-item>
        <el-button type="primary" :disabled="!applicable" @click="preview"><AppIcon name="play"/>{{tr('run')}}</el-button>
      </el-form>
      <div aria-live="polite">
        <el-empty v-if="!records.length" :description="tr(applicable?'try':'noSimulation')"/>
        <el-timeline v-else>
          <el-timeline-item v-for="(record,i) in records" :key="i" :type="record.warn?'warning':'primary'">{{record.text}}</el-timeline-item>
        </el-timeline>
      </div>
    </div>
  </div>
</template>
<style scoped>
.scenario-preview{display:grid;gap:var(--app-section-gap);min-width:0}
.sample-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr));gap:var(--app-section-gap);overflow-wrap:anywhere}
</style>
