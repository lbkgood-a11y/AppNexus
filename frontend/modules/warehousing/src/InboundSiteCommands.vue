<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessageBox } from "element-plus";
import { FloatingError } from "@appnexus/ui";
import type { InboundWorkbenchApi, SiteCommandAction, SiteCommandStatus } from "./inboundWorkbench";

/** 触发及刷新车次设备回执。每次重试使用原 UUID，不作为已执行确认。 */
const props=defineProps<{taskId:string;status:string;can:(permission:string)=>boolean;
  api:Pick<InboundWorkbenchApi,"siteCommand"|"siteCommandStatus">;errorText:(cause:unknown)=>string}>();
const { t } = useI18n();
const actions=[
  {key:"gate",operation:"BulkInboundTask.raise_site_gate",labelKey:"inboundExecution.site.raiseGate"},
  {key:"call",operation:"BulkInboundTask.call_site_number",labelKey:"inboundExecution.site.callNumber"},
  {key:"print",operation:"BulkInboundTask.print_site_ticket",labelKey:"inboundExecution.site.printTicket"}
] as const;
const visible=computed(()=>actions.filter(action=>props.can(action.operation)));
const active=computed(()=>["ARRIVED","WORKING","READY_TO_RECEIVE"].includes(props.status));
type Attempt={id:string;status?:SiteCommandStatus;busy:boolean;error:string};
const attempts=ref<Partial<Record<SiteCommandAction,Attempt>>>({});
const labels=computed<Record<SiteCommandStatus["state"],string>>(()=>({
  PENDING:t("inboundExecution.site.statePending"),SUCCEEDED:t("inboundExecution.site.stateSucceeded"),
  FAILED:t("inboundExecution.site.stateFailed"),TIMED_OUT:t("inboundExecution.site.stateTimedOut")
}));
let revision=0;
const timers=new Map<SiteCommandAction,ReturnType<typeof setTimeout>>();

function clear(){
  revision++;
  for(const timer of timers.values())clearTimeout(timer);
  timers.clear();
}
watch(()=>props.taskId,()=>{
  clear();
  attempts.value={};
});
onUnmounted(clear);

function refreshLater(action:SiteCommandAction,id:string,generation:number){
  const current=attempts.value[action];
  if(revision!==generation||!current||current.status?.state!=="PENDING")return;
  clearTimeout(timers.get(action));
  timers.set(action,setTimeout(async()=>{
    if(revision!==generation)return;
    try{
      const result=await props.api.siteCommandStatus(props.taskId,id);
      if(revision===generation&&attempts.value[action]?.id===id) {
        current.status=result;
        current.error="";
      }
    }catch(cause){
      if(revision!==generation)return;
      current.error=props.errorText(cause);
      const status=(cause as {response?:{status?:number}}).response?.status;
      if(status===401||status===403||status===404)return;
    }
    refreshLater(action,id,generation);
  },1000));
}

async function send(action:typeof actions[number]){
  if(!active.value||!props.can(action.operation))return;
  const previous=attempts.value[action.key];
  if(previous?.busy||previous?.status?.state==="PENDING")return;
  const selected=props.taskId;
  const generation=revision;
  const retry=previous?.status?.state==="TIMED_OUT";
  const unresolved=previous&&!previous.status;
  if(action.key==="gate"&&!retry&&!unresolved) {
    const confirmed=await ElMessageBox.confirm(t("inboundExecution.site.confirmGatePrompt"),
      t("inboundExecution.site.confirmGateTitle"),{type:"warning"}).then(()=>true,()=>false);
    if(!confirmed||revision!==generation||!active.value)return;
  }
  if(attempts.value[action.key]?.busy||attempts.value[action.key]?.status?.state==="PENDING")return;
  const id=retry||unresolved?previous!.id:crypto.randomUUID();
  attempts.value[action.key]={id,status:previous?.id===id?previous.status:undefined,busy:true,error:""};
  const entry=attempts.value[action.key]!;
  try{
    const result=await props.api.siteCommand(selected,action.key,id,retry);
    if(revision===generation){
      entry.status=result;
      refreshLater(action.key,id,generation);
    }
  }catch(cause){
    if(revision===generation)entry.error=props.errorText(cause);
  }finally{
    if(revision===generation)entry.busy=false;
  }
}
</script>

<template>
  <section v-if="visible.length" :aria-label="t('inboundExecution.site.commandsTitle')" class="flex min-w-0 flex-col gap-2">
    <h2>{{ t("inboundExecution.site.commandsTitle") }}</h2>
    <div v-for="action in visible" :key="action.key" class="flex flex-col gap-2">
      <el-button v-operation="action.operation" :loading="attempts[action.key]?.busy" :disabled="!active || attempts[action.key]?.status?.state==='PENDING'"
        @click="send(action)">
        {{ t(action.labelKey) + (attempts[action.key]?.status?.state==='TIMED_OUT' ? t('inboundExecution.site.retrySuffix') : '') }}
      </el-button>
      <div v-if="attempts[action.key]?.status" class="flex flex-wrap gap-2" role="status">
        <el-tag :type="attempts[action.key]?.status?.state==='SUCCEEDED'?'success':'info'">
          {{ labels[attempts[action.key]!.status!.state] }}
        </el-tag>
        <el-tag v-if="attempts[action.key]?.status?.simulated" type="warning">{{ t("inboundExecution.site.simulatedAck") }}</el-tag>
      </div>
      <FloatingError :title="attempts[action.key]?.error" />
    </div>
  </section>
</template>
