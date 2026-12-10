<script setup lang="ts">
/** 业务对象关系导航。移动只改变本次查看的位置，连线端点来自原契约，不改写权限、流程或触发顺序。 */
import {computed,ref,onMounted,onBeforeUnmount,watch} from 'vue';
import {useI18n} from 'vue-i18n';
import {AppIcon} from '@appnexus/icons';
import {graph,type Journey,type Layer,type RelationNode} from './scenario';
const props=defineProps<{targets:{type:string;nameZh:string;nameEn:string}[];journey:Journey;active:string;expanded:boolean}>();
const emit=defineEmits<{connect:[target:string];pick:[node:RelationNode];expand:[]}>();
const {t,locale}=useI18n();
const tr=(key:string)=>t('businessObject.journey.'+key);
const layer=ref<Layer>('business'),host=ref<HTMLElement>(),width=ref(0);
const pending=ref(''),candidate=ref(''),wire=ref<{x:number;y:number}>(),tray=ref<HTMLElement>();
const choices=computed(()=>props.journey.modes.includes('arrival')?[{type:props.journey.target,nameZh:tr('task'),nameEn:tr('task')},...props.targets]:props.targets);
const source=computed(()=>props.journey.modes.includes('arrival')?(pending.value===props.journey.target?tr('arrival'):tr('task')):props.journey.name+' · '+tr(props.journey.trigger));
watch(()=>[props.journey.descriptor.objectType,props.journey.trigger],()=>{pending.value='';candidate.value='';wire.value=undefined;});
/** 临时端点只引用服务端提供的操作目录，释放到其他位置不改动草稿。 */
function draw(e:PointerEvent){
 if(!wire.value||!tray.value)return;
 const rect=tray.value.getBoundingClientRect();wire.value={x:e.clientX-rect.left,y:e.clientY-rect.top};
}
function begin(e:PointerEvent){
 if(!pending.value||e.button!==0||!e.isPrimary)return;
 (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);wire.value={x:0,y:0};draw(e);
}
function finish(e:PointerEvent){
 if(wire.value&&document.elementFromPoint(e.clientX,e.clientY)?.closest('.draft-port')===tray.value?.querySelector('.draft-port'))connect();
 wire.value=undefined;
}
function connect(){
 if(!pending.value||!choices.value.some(c=>c.type===pending.value))return;
 emit('connect',pending.value);pending.value='';candidate.value='';
}
const layout=computed(()=>graph(props.journey,layer.value,tr));
const offsets=ref<Record<string,{x:number;y:number}>>({});
const mobile=computed(()=>width.value<440);
const nodeWidth=computed(()=>Math.max(1,Math.min(190,(width.value-60)/3)));
const height=computed(()=>Math.max(330,Math.max(...layout.value.nodes.map(n=>n.row))*117+8));
const boxes=computed(()=>layout.value.nodes.map(n=>{
  const move=offsets.value[layer.value+n.id]??{x:0,y:0};
  const x=(n.col-0.5)*width.value/3;
  return {...n,x:x+move.x,y:58+(n.row-1)*117+move.y};
}));
const paths=computed(()=>layout.value.edges.flatMap((e,i)=>{
  const a=boxes.value.find(n=>n.id===e.from),b=boxes.value.find(n=>n.id===e.to);
  if(!a||!b)return [];
  const h=a.row===b.row,u=Math.sign(b.x-a.x)||1;
  const x=a.x+(h?u*nodeWidth.value/2:0),y=a.y+(h?0:36);
  const X=b.x-(h?u*nodeWidth.value/2:0),Y=b.y-(h?0:36);
  const mid=(y+Y)/2,center=(x+X)/2;
  // 多排分支的长连线从列间隙绕行，不穿越中间的节点内容。
  const side=b.col===3?width.value*2/3:width.value/3;
  const d=h?`M ${x} ${y} H ${center} V ${Y} H ${X}`:b.row-a.row>1?
    `M ${x} ${y} V ${y+15} H ${side} V ${Y-15} H ${X} V ${Y}`:
    `M ${x} ${y} V ${mid} H ${X} V ${Y}`;
  return [{...e,i,x,y,X,Y,d,mid,angle:h?(u>0?0:180):90}];
}));
let observer:ResizeObserver|undefined;
onMounted(()=>{
  observer=new ResizeObserver(entries=>{
    const next=entries[0].contentRect.width;
    if(next&&width.value!==next){width.value=next;offsets.value={};}
  });
  if(host.value)observer.observe(host.value);
});
onBeforeUnmount(()=>observer?.disconnect());
function reset(){offsets.value={};}
function selectLayer(value:Layer){layer.value=value;}
defineExpose({selectLayer,reset,currentLayer:()=>layer.value});
let drag:{key:string;id:number;x:number;y:number;from:{x:number;y:number};last:{x:number;y:number}}|undefined;
function start(event:PointerEvent,node:RelationNode){
  if(mobile.value||event.button!==0||!event.isPrimary)return;
  const key=layer.value+node.id,from=offsets.value[key]??{x:0,y:0};
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  drag={key,id:event.pointerId,x:event.clientX,y:event.clientY,from,last:from};
}
/** 限定在可视画布并阻止覆盖其他节点。 */
function move(event:PointerEvent){
  if(!drag||event.pointerId!==drag.id)return;
  const current=drag,key=current.key;
  const n=boxes.value.find(b=>layer.value+b.id===key);if(!n)return;
  const left=nodeWidth.value/2+3;
  const x=Math.max(left,Math.min(width.value-left,(n.col-.5)*width.value/3+current.from.x+event.clientX-current.x));
  const y=Math.max(39,Math.min(height.value-39,58+(n.row-1)*117+current.from.y+event.clientY-current.y));
  if(boxes.value.some(b=>b.id!==n.id&&Math.abs(b.x-x)<nodeWidth.value+4&&Math.abs(b.y-y)<76))return;
  offsets.value[key]={x:x-(n.col-.5)*width.value/3,y:y-58-(n.row-1)*117};
}
function end(){drag=undefined;}
watch(layer,end);
</script>
<template>
  <section class="relation-canvas" :aria-label="tr('canvas')">
    <div class="canvas-tools">
      <el-radio-group v-model="layer" size="small" :aria-label="tr('canvas')">
        <el-radio-button v-for="k in ['business','resources','downstream']" :key="k" :value="k">{{tr(k)}}</el-radio-button>
      </el-radio-group>
      <div>
        <el-button text size="small" @click="reset"><AppIcon name="refresh"/>{{tr('reset')}}</el-button>
        <el-button text size="small" @click="emit('expand')"><AppIcon :name="expanded?'fullscreenExit':'fullscreen'"/>{{tr(expanded?'restore':'expand')}}</el-button>
      </div>
    </div>
    <div v-if="choices.length" class="draft-tools">
      <el-select v-model="candidate" :placeholder="tr('chooseTarget')" size="small" style="width:190px">
        <el-option v-for="c in choices" :key="c.type" :value="c.type" :label="locale.startsWith('zh')?c.nameZh:c.nameEn"/>
      </el-select>
      <el-button size="small" type="primary" plain :disabled="!candidate||(!journey.target&&journey.branches.length===8)" @click="pending=candidate">{{tr('addNode')}}</el-button>
      <div v-if="pending" ref="tray" class="wire-tray">
        <span class="source-port" @pointerdown="begin" @pointermove="draw" @pointerup="finish" @pointercancel="wire=undefined" @lostpointercapture="wire=undefined">{{source}} ●</span>
        <svg v-if="wire" class="live-wire"><line x1="25%" y1="50%" :x2="wire.x" :y2="wire.y" stroke="currentColor" stroke-width="2"/></svg>
        <el-button class="draft-port" type="primary" plain @click="connect">{{tr('connectNode')}} · {{pending}}</el-button>
        <el-button text @click="pending=''">{{tr('cancelNode')}}</el-button>
      </div>
      <small v-if="pending">{{tr('wireHelp')}}</small>
    </div>
    <div ref="host"  class="graph-board" :class="{compact:mobile}" :style="mobile?{}:{height:height+'px'}">
      <svg v-if="!mobile" class="wires" :width="width" :height="height" aria-hidden="true">
        <g v-for="edge in paths" :key="edge.i" :class="{reference:edge.reference}">
          <path :d="edge.d" stroke="currentColor" fill="none" stroke-width="1.5" :stroke-dasharray="edge.reference?'4 3':undefined"/>
          <circle :cx="edge.x" :cy="edge.y" r="2.5" fill="currentColor"/>
          <path d="M0 0 L-6 -3 L-6 3 Z" fill="currentColor" :transform="'translate('+edge.X+' '+edge.Y+') rotate('+edge.angle+')'"/>
        </g>
        <g v-for="edge in paths" :key="'caption'+edge.i">
          <text v-if="edge.label" :x="edge.X" :y="edge.mid+4" text-anchor="middle">{{edge.label}}</text>
        </g>
      </svg>
      <template v-for="n in boxes" :key="n.id">
        <small v-if="mobile&&layout.edges.some(e=>e.to===n.id)" class="edge-caption">
          {{layout.edges.filter(e=>e.to===n.id).map(e=>boxes.find(b=>b.id===e.from)?.label+' → '+e.label).join(' · ')}}
        </small>
        <div class="node" :style="mobile?{}:{width:nodeWidth+'px',left:n.x+'px',top:n.y+'px'}">
          <el-button :data-node="n.id" :plain="true" :type="active===n.id?'primary':n.warn?'warning':'default'" :aria-pressed="active===n.id" @click="emit('pick',n)">
            <span class="node-label">
              <AppIcon :name="n.icon" :size="18"/>
              <span><strong :title="n.label">{{n.label}}</strong><small :title="n.hint">{{n.hint}}</small></span>
            </span>
          </el-button>
          <span v-if="!mobile" class="grip" aria-hidden="true" @pointerdown="start($event,n)" @pointermove="move" @pointerup="end" @lostpointercapture="end" @pointercancel="end"><AppIcon name="drag"/></span>
        </div>
      </template>
    </div>
    <div class="canvas-tools legend">
      <span>{{tr('actionLine')}}</span><span>{{tr('refLine')}}</span>
      <small>{{tr(mobile?'tap':'drag')}}</small>
    </div>
  </section>
</template>
<style scoped>
.draft-tools,.wire-tray{display:flex;align-items:center;flex-wrap:wrap;gap:8px;padding:6px;position:relative}
.wire-tray{width:100%;justify-content:space-between;background:var(--el-fill-color-light)}
.source-port{touch-action:none;cursor:crosshair;user-select:none;color:var(--el-color-primary);padding:8px}
.live-wire{position:absolute;inset:0;width:100%;height:100%;pointer-events:none;color:var(--el-color-primary)}
.draft-port{max-width:100%;overflow:hidden}

.relation-canvas{min-width:0;border:1px solid var(--el-border-color-lighter);border-radius:var(--el-border-radius-base);align-self:start;overflow:hidden}
.canvas-tools{display:flex;align-items:center;justify-content:space-between;gap:var(--app-section-gap);flex-wrap:wrap;padding:var(--app-content-padding)}
.graph-board{position:relative;background-color:var(--el-fill-color-lighter);background-image:radial-gradient(var(--el-border-color) 1px,transparent 1px);background-size:16px 16px}
.wires{position:absolute;inset:0;color:var(--el-color-primary);pointer-events:none}
.wires .reference{color:var(--el-text-color-secondary)}
.wires text{font-size:var(--el-font-size-extra-small);fill:var(--el-text-color-regular);stroke:var(--el-fill-color-lighter);stroke-width:5;paint-order:stroke}
.node{position:absolute;transform:translate(-50%,-50%);container-type:inline-size}
.node .el-button{width:100%;height:72px;justify-content:flex-start;box-shadow:var(--el-box-shadow-lighter);padding-inline:var(--app-content-padding)}
.node-label{display:grid;align-items:center;gap:6px;grid-template-columns:18px minmax(0,1fr);width:calc(100cqi - 2 * var(--app-content-padding) - 19px);text-align:start;line-height:1.6}
.node-label strong,.node-label small{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.node-label small,.edge-caption,.legend{font-size:var(--el-font-size-extra-small);color:var(--el-text-color-secondary)}
.node-label>span{min-width:0}
.node-label strong{font-weight:600}
.grip{position:absolute;right:2px;top:3px;touch-action:none;cursor:grab;color:var(--el-text-color-secondary)}
.grip:active{cursor:grabbing}
.compact{display:grid;gap:var(--app-section-gap);padding:var(--app-content-padding)}
.compact .node{position:relative;transform:none;min-width:0}
.compact .el-button{height:auto;min-height:48px}
.legend span::before{content:'';display:inline-block;width:18px;vertical-align:middle;margin-inline-end:4px;border-top:2px solid var(--el-color-primary)}
.legend span:nth-child(2)::before{border-top:1px dashed var(--el-text-color-secondary)}
</style>
