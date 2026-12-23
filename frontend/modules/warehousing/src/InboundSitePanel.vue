<script setup lang="ts">
import { onUnmounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import type { InboundSiteReading } from "./inboundWorkbench";

/** 独立轮询现场数据，避免刷新或覆盖正在填写的业务磅票。 */
const props=defineProps<{taskId:string;read:(id:string)=>Promise<InboundSiteReading>}>();
const { locale, t } = useI18n();
const reading=ref<InboundSiteReading>();
let revision=0;
let timer:ReturnType<typeof setTimeout>|undefined;

async function poll(id:string,generation:number){
  let retry=true;
  try {
    const result=await props.read(id);
    if(generation===revision)reading.value=result;
  }catch(cause){
    if(generation===revision)reading.value=undefined;
    const status=(cause as {response?:{status?:number}})?.response?.status;
    retry=status!==401 && status!==403 && status!==404;
  }finally{
    if(generation===revision && retry)timer=setTimeout(()=>poll(id,generation),3000);
  }
}
watch(()=>props.taskId,id=>{
  revision++;
  clearTimeout(timer);
  reading.value=undefined;
  if(id)void poll(id,revision);
},{immediate:true});
onUnmounted(()=>{
  revision++;
  clearTimeout(timer);
});
</script>

<template>
  <section :aria-label="t('inboundExecution.site.devicesLabel')" class="flex min-w-0 flex-col gap-2">
    <el-tag v-if="reading?.simulated" type="warning">{{ t("inboundExecution.site.simulatedDevice") }}</el-tag>
    <template v-if="reading?.state==='LIVE'">
      <div class="flex flex-wrap items-center gap-2" role="status">
        <strong>{{ reading.kg }} kg</strong>
        <el-tag :type="reading.stable?'success':'warning'">
          {{ t(reading.stable ? 'inboundExecution.site.stable' : 'inboundExecution.site.unstable') }}
        </el-tag>
      </div>
      <span>{{ reading.station }}</span>
      <time v-if="reading.observedAt" :datetime="reading.observedAt">{{ new Date(reading.observedAt).toLocaleString(locale) }}</time>
      <el-image v-if="reading.capture" :src="reading.capture" fit="contain" :alt="t('inboundExecution.site.currentCaptureAlt')" />
    </template>
    <el-empty v-else :image-size="56" :description="t(reading?.state==='STALE'
      ? 'inboundExecution.site.readingExpired' : 'inboundExecution.site.noData')" />
  </section>
</template>
