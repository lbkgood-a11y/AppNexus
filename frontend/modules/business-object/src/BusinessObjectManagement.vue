<script setup lang="ts">
import {checkStatus, groupStatus, summarizeChecks, type CheckStatus} from './readiness';
import {capabilityDirectory,instanceReferences} from './capabilityDirectory';
import type {EncoderRow} from './index';
import RelationCanvas from './RelationCanvas.vue';
import ScenarioPreview from './ScenarioPreview.vue';
import type { Journey,RelationNode } from './scenario';
import type { PlatformIconName } from '@appnexus/icons';
import { declaredOutcomes } from './declaredOutcomes';
import CodingConfiguration from "./CodingConfiguration.vue";
import StudioRuntime from "./StudioRuntime.vue";
import CreationPlanEditor from "./CreationPlanEditor.vue";
import OperationPlanEditor from "./OperationPlanEditor.vue";
import { VxeTable, VxeColumn } from "@appnexus/ui";
import { setErrorFeedback } from "@appnexus/ui";
import { AppPagination } from "@appnexus/ui";
import { AppIcon } from "@appnexus/icons";
import { FloatingError } from "@appnexus/ui";
import { InfoHint } from "@appnexus/ui";
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox, type FormInstance } from "element-plus";
import { BusinessWorkspace, ManagedDialog, ManagementTable, TabbedDetailTemplate, PageHeader, type ManagementColumn } from "@appnexus/ui";
import type { Binding, Descriptor, BusinessObjectApi,PageRelationshipEditor,PageRelationship } from "./index";
import {pageOperations,selectPageOperation,hasPageOperation} from './pageOperation';

/** 平台目录与租户绑定共用列表；模式由构建入口固定，所有接口仍在服务端鉴权。 */
const props = defineProps<{ allowed?:(code:string)=>boolean; api: BusinessObjectApi; platform?: boolean; errorText: (e: unknown) => string }>();
const { t, locale } = useI18n(); const router = useRouter();
const registryOpen=ref(false),registrySearch=ref('');
const registryRows=ref<Awaited<ReturnType<BusinessObjectApi['capabilities']>>>([]);
const registryColumns=computed<ManagementColumn[]>(()=>[
  {key:'code',prop:'code',label:t('businessObject.code'),minWidth:160},
  {key:'name',label:t('businessObject.name'),minWidth:150},
  {key:'owner',prop:'owner',label:t('businessObject.module'),minWidth:175},
  {key:'version',prop:'version',label:t('businessObject.contractVersion'),width:120},
  {key:'state',label:t('businessObject.registry.state'),minWidth:130},
  {key:'references',label:t('businessObject.directoryConsumers'),minWidth:280}
]);
const registryFiltered=computed(()=>registryRows.value.filter(row=>
  [row.code,row.nameZh,row.nameEn,row.owner,...row.references.flatMap(r=>[r.operation,r.contract])]
    .some(value=>value.toLowerCase().includes(registrySearch.value.trim().toLowerCase()))));
/** 每次进入重新授权，拒绝响应不得留下上次租户的引用。 */
async function loadRegistry(){
  registryRows.value=[];
  await run(async()=>{registryRows.value=await props.api.capabilities();registryOpen.value=true;});
}
/** 仅从已授权的对象目录导航，回到使用方后仍由原专业接口核对配置。 */
async function followReference(type:string,contract:string){
  const item=rows.value.find(r=>r.descriptor.objectType===type);
  if(!item)return;
  await open(item.descriptor);
  if(dialog.value&&selected.value?.objectType===type){
    if(!props.platform)changeSurface('definition');
    detailTab.value='capabilities';capabilityQuery.value=contract;
  }
}
const rows = ref<Awaited<ReturnType<BusinessObjectApi['catalog']>>>([]);
const loading=ref(false), busy=ref(false), error=ref(""), page=ref(1), size=ref(20);
const emptyFilters = {
  keyword: '',
  category: undefined as Descriptor['category'] | undefined,
  state: undefined as 'enabled' | 'disabled' | undefined
};
const searchFilters = ref({ ...emptyFilters });
const appliedFilters = ref({ ...emptyFilters });
const states = ['enabled', 'disabled'] as const;
const selected=ref<Descriptor>(), dialog=ref(false), revision=ref(-1), published=ref(0), bindings=ref<Binding[]>([]);
/** 两个管理域均来自当前对象契约；目录只读展示条件字段和字段限制。 */
const accessDomains=computed(()=>[selected.value?.dataAccess,selected.value?.dataAccess?.otherDomain].flatMap(domain=>domain?[domain]:[]));
/** 与授权元数据的公开范围一致；历史组织或人员范围仍由原执行协议处理。 */
const accessOperations=computed(()=>accessDomains.value.flatMap(domain=>
  (selected.value?.operations??[]).map(operation=>({
    ...operation,scopes:(domain.operationScopes[operation.operationCode]??[]).flatMap(scope=>{
      if(scope==='ALL')return [scope];
      if(scope!=='RULES')return [];
      if(operation.permissionCode.endsWith(':create'))return [scope];
      const hasConditions=domain.dimensions?.some(field=>!field.operationCodes?.length||field.operationCodes.includes(operation.operationCode));
      return hasConditions?['RECORDS','RULES']:['RECORDS'];
    }),
    guarded:domain.standardCrud?.operations.includes(operation.operationCode)??false,
    scope:domain.scope
  })).filter(operation=>operation.scopes.length)));
const scopeResources=computed(()=>accessDomains.value.flatMap(domain=>
  domain.resources.map(resource=>({...resource,scope:domain.scope,
    parent:domain.resources.find(item=>item.resource===resource.parentResource),
    ownership:resource.parentResource?undefined:domain.dimensions?.find(field=>field.field===domain.standardCrud?.ownershipField)
  }))));
const conditionFields=computed(()=>accessDomains.value.flatMap(domain=>(domain.dimensions??[]).map(field=>({
  ...field,
  applicableOperations:selected.value?.operations.filter(operation=>
    (domain.operationScopes[operation.operationCode]??[]).includes('RULES')&&
    (!field.operationCodes?.length||field.operationCodes.includes(operation.operationCode)))??[]
}))));
const protectedFields=computed(()=>accessDomains.value.flatMap(domain=>domain.resources.flatMap(resource=>
  resource.fields.map(field=>({...field,resourceNameZh:resource.nameZh,resourceNameEn:resource.nameEn})))));
const workflows=ref<Record<string,Awaited<ReturnType<BusinessObjectApi['workflows']>>>>({}), tenants=ref<Awaited<ReturnType<BusinessObjectApi['tenants']>>>([]), grants=ref<Awaited<ReturnType<BusinessObjectApi['grants']>>>([]);
const tenant=ref("");
const grantDialog = ref(false);
const objectInfoOpen = ref(false);
/** 概览与授权表共用有效记录，收回后租户重新进入可选范围。 */
const activeGrants = computed(() => grants.value.filter(row => row.enabled));
const grantCandidates = computed(() => {
  const active = new Set(activeGrants.value.map(row => row.tenant_id));
  return tenants.value.filter(row => !active.has(row.id));
});
const checks=ref<Awaited<ReturnType<BusinessObjectApi['readiness']>>>([]);
/** 按服务端操作分组，仅聚合三项基础检查；缺失项显示未检查，不将缺失或未知状态当成功。 */
const readinessRows=computed(()=>[...new Set(checks.value.map(check=>check.operationCode))].map(operationCode=>{
 const operation=selected.value?.operations.find(item=>item.operationCode===operationCode);
 const items=checks.value.filter(item=>item.operationCode===operationCode);
 const state=(code:string)=>groupStatus(items.filter(item=>item.code===code));
 return {operationCode,name:selected.value?.objectType==='BusinessPartner'&&['list','create','update','setStatus'].includes(operationCode)?t('businessObject.partnerOperations.'+operationCode):operation?(locale.value.startsWith('zh')?operation.nameZh:operation.nameEn):operationCode,
  enabled:state('TYPE_ENABLED'),connected:state('PAGE_RELATION'),published:state('PUBLISHED_BINDING')};
}));
/** 流程、打印及实时依赖保留在补充检查中，避免汇总时丢失失败信息。 */
const dependencyChecks=computed(()=>checks.value.filter(item=>!['TYPE_ENABLED','PAGE_RELATION','PUBLISHED_BINDING'].includes(item.code)));
const readinessText=(value:boolean|undefined)=>t(value===undefined?'businessObject.unchecked':value?'businessObject.checkYes':'businessObject.checkNo');
async function inspectReadiness(){if(!selected.value)return;await run(()=>readChecks(selected.value!.objectType));}
/** 只接受当前对象最后一次检查，失败时不沿用上次成功结果。 */
async function readChecks(type:string){
  const request=++checkRequest;
  checkState.value='loading';checks.value=[];
  try{
    const result=await props.api.readiness(type);
    if(request===checkRequest){checks.value=result;checkState.value='loaded';}
  }catch(e){if(request===checkRequest){checkState.value='failed';throw e;}}
}
/** 仅查询声明编码字段的租户对象，不发号、不加载规则候选。 */
async function readCoding(type:string){
  const request=++codingRequest;
  codingState.value='loading';
  try{
    const result=await props.api.encoders(type);
    if(request===codingRequest){encoderRows.value=result;codingState.value='loaded';}
  }catch{if(request===codingRequest)codingState.value='failed';}
}
/** 页签只管理展示，切换使用既有实例保留草稿；保存/发布仅作用于业务绑定。 */
const detailTab=ref('declaration');
const savedFeedback=ref('');
const pageEditor=ref<PageRelationshipEditor>({revision:-1,relationships:[],candidates:[]});
/** 已接入关系只读，搜索限定当前业务对象；管控使用独立接口并要求原因。 */
const entryQuery=ref(''),entryPage=ref(1);
const contractQuery = ref('');
/** 只筛选目录已返回的契约，匹配能力引用时保留该操作的全部能力。 */
const contractRows = computed(() => {
  const operations = selected.value?.operations ?? [];
  const query = contractQuery.value.trim().toLowerCase();
  if (!query) return operations;
  return operations.filter(op => {
    const contract = op.interaction;
    return [op.nameZh, op.nameEn, op.operationCode, op.operationId, op.permissionCode,
      contract.code, contract.trigger, t('businessObject.triggers.' + contract.trigger),
      ...contract.capabilities.flatMap(item => [item.reference, item.dataContract, item.service,
        t('businessObject.services.' + item.service)])
    ].some(value => value?.toLowerCase().includes(query));
  });
});

/** 仅展示输入字段标识，忽略缺少字符串键的声明，不展开业务值。 */
function contractInputKeys(fields: unknown[]): string {
  return fields.flatMap(field => field && typeof field === 'object' && 'key' in field &&
    typeof field.key === 'string' ? [field.key] : []).join(', ') || '—';
}
type CatalogEntry = PageRelationshipEditor['candidates'][number] & { controllable:boolean };
const entryDetail = ref<CatalogEntry>();
/** 以服务端候选为准，补回仅声明的主操作与别名，未列入候选的入口只读。 */
const catalogEntries = computed(() => {
  const rows = new Map<string,CatalogEntry>();
  for (const item of pageEditor.value.candidates) {
    rows.set(item.operationId, {...item, controllable:true});
  }
  for (const op of selected.value?.operations ?? []) {
    for (const item of [op,...(op.aliases ?? [])]) {
      if (!item.pageOperation || rows.has(item.operationId)) continue;
      rows.set(item.operationId, {
        operationId:item.operationId, compatibleOperationCode:op.operationCode,
        permissionCode:op.permissionCode, pageOperation:item.pageOperation, controllable:false
      });
    }
  }
  return [...rows.values()];
});
/** 名称、页面路径和接口按字面量检索，保留原操作编码检索能力。 */
const entryRows = computed(() => {
  const query = entryQuery.value.trim().toLowerCase();
  return catalogEntries.value.filter(row => {
    const page = row.pageOperation;
    return [row.operationId,row.compatibleOperationCode,page.nameZh,page.nameEn,
      page.pagePath,page.apiPath,page.method, row.permissionCode,
      [page.method,page.apiPath].join(' ')].some(value => value?.toLowerCase().includes(query));
  });
});
const entryEnabled=(key:string)=>pageEditor.value.relationships.some(r=>r.operationId===key);
async function controlEntry(operation:string){
  if(!selected.value)return;
  const enabled=!entryEnabled(operation);
  let reason:string;
  try{reason=(await ElMessageBox.prompt(t('businessObject.controlReason'),t(enabled?'businessObject.enableEntry':'businessObject.disableEntry'),{inputValidator:value=>!!value?.trim()&&value.length<=200, inputErrorMessage:t('businessObject.controlReason'),type:'warning'})).value;}catch{return;}
  await run(async()=>{pageEditor.value=await props.api.controlPage(selected.value!.objectType,pageEditor.value.revision,operation,enabled,reason);ElMessage.success(t('businessObject.saved'));});
}
/** 目录反查与对象侧共用同一批授权数据，不发起跨对象配置请求。 */
const directory=computed(()=>capabilityDirectory(rows.value.map(r=>r.descriptor)));
const encoderRows=ref<EncoderRow[]>([]);
const ruleVersions=ref<Awaited<ReturnType<BusinessObjectApi['codingRuleOptions']>>>([]);
type ReadState='loading'|'loaded'|'failed'|'unknown';
const codingState=ref<ReadState>('unknown'),checkState=ref<ReadState>('unknown');
let codingRequest=0,checkRequest=0;
/** 进入能力编辑器后以其最新回读为准，丢弃较早的概览响应。 */
function acceptEncoders(type:string,items:EncoderRow[],rules:typeof ruleVersions.value,state:ReadState){
  if(type!==selected.value?.objectType)return;
  codingRequest++;codingState.value=state;encoderRows.value=items;ruleVersions.value=rules;
}
const capabilityQuery=ref('');
/** 仅从当前对象声明回填操作名称，缺少名称时保留原操作标识。 */
const capabilityOperations = computed(() => new Map(
  selected.value?.operations.map(op => [op.operationCode, {
    id:op.operationId, label:locale.value.startsWith('zh') ? op.nameZh : op.nameEn
  }])
));
/** 平台目录只读已授权的引用关系，专业实例仅在租户工作台解析。 */
const capabilityRows = computed(() => directory.value
  .filter(item => item.owner === selected.value?.objectType)
  .map(item => ({
    ...item,
    operationName:capabilityOperations.value.get(item.code)?.label,
    serviceName:t('businessObject.guide.capabilityServices.' + item.service),
    consumers:directory.value.filter(other => other.key === item.key)
      .map(other => other.operation + ' @' + other.ownerVersion),
    instances:props.platform ? [] : instanceReferences(item, bindings.value, encoderRows.value,
      workflows.value[item.code] ?? [], printScenes.value[item.code] ?? [], ruleVersions.value, checks.value.filter(check=>['PASSED','FAILED'].includes(checkStatus(check))))
  })));
const visibleCapabilities = computed(() => {
  const query = capabilityQuery.value.trim().toLowerCase();
  if (!query) return capabilityRows.value;
  return capabilityRows.value.filter(row => [
    row.operation, row.operationName, row.service, row.serviceName, row.contract,
    ...row.consumers, ...row.instances.map(item => item.reference)
  ].some(value => value?.toLowerCase().includes(query)));
});
const printScenes=ref<Record<string,Awaited<ReturnType<BusinessObjectApi['scenes']>>>>({});
const operationAction=(d:Descriptor,key:string)=>pageOperations(d).find(a=>a.operationId===key);
/** 按绑定 ID 管理在场表单，避免弹窗重开/重载后数组残留旧表单造成静默校验失败。 */
const bindingForms=new Map<string,FormInstance>();
function bindForm(id:string,form:unknown){if(form)bindingForms.set(id,form as FormInstance);else bindingForms.delete(id);}
const bindingRules=computed(()=>({name:[{required:true,whitespace:true,max:100,message:t('businessObject.required'),trigger:'blur'}],operationId:[{required:true,message:t('businessObject.selectPageOperation'),trigger:'change'}],definitionId:[{required:true,message:t('businessObject.required'),trigger:'change'}]}));
/** 编码声明通过字段键复用业务事实名称；旧契约缺少名称时仍展示字段键。 */
const codingFieldLabels=computed(()=>new Map(selected.value?.fields.map(field=>[
  field.key,locale.value.startsWith('zh')?field.nameZh:field.nameEn
])));
/** 页头状态与目录行共用授权返回值，缺少记录时不推断停用。 */
const selectedCatalogRow = computed(() => rows.value.find(row =>
  row.descriptor.objectType === selected.value?.objectType
));
const name=(d:Descriptor)=>locale.value.startsWith('zh')?d.nameZh:d.nameEn;
const categories = computed(() => [...new Set(rows.value.map(row => row.descriptor.category))].sort());
/** 仅筛选当前管理域已获准读取的目录；空条件不限，筛选先于分页。 */
const filtered = computed(() => {
  const { keyword, category, state } = appliedFilters.value;
  const normalizedKeyword = keyword.toLowerCase();
  return rows.value.filter(({ descriptor, enabled }) =>
    (!category || descriptor.category === category) &&
    (!state || state === (enabled ? 'enabled' : 'disabled')) &&
    [descriptor.objectType, descriptor.module, name(descriptor)].some(value =>
      value.toLowerCase().includes(normalizedKeyword)
    )
  );
});
function applyFilters() {
  appliedFilters.value = { ...searchFilters.value };
  page.value = 1;
}
function resetFilters() {
  searchFilters.value = { ...emptyFilters };
  applyFilters();
}
const paged=computed(()=>filtered.value.slice((page.value-1)*size.value,page.value*size.value));
const columns=computed<ManagementColumn[]>(()=>[
  {key:'state',label:t('businessObject.state'),width:110}, {key:'objectType',label:t('businessObject.code'),minWidth:180},
  {key:'name',label:t('businessObject.name'),minWidth:160},
  {key:'category',label:t('businessObject.category'),minWidth:140},{key:'module',label:t('businessObject.module'),minWidth:100},
  {key:'version',label:t('businessObject.contractVersion'),width:140},
  {key:'operations',label:t('businessObject.operations'),minWidth:240,fixed:'right'}
]);
async function run(action:()=>Promise<void>) {busy.value=true;error.value='';try{await action();}catch(e){await setErrorFeedback(error, props.errorText(e));}finally{busy.value=false;}}
async function load(){loading.value=true;error.value='';try{rows.value=await props.api.catalog();}catch(e){await setErrorFeedback(error, props.errorText(e));}finally{loading.value=false;}}
async function open(d:Descriptor){
  if(dialog.value&&(bindingChanged.value||hasProposal.value)){
    try{await ElMessageBox.confirm(t('businessObject.studio.discard'),t('businessObject.reload'),{type:'warning'});}catch{return;}
  }
  if(!dialog.value){
    surface.value='definition';step.value=0;scene.value='';activeNode.value='';expanded.value=false;
    receipt.value=[];detailTab.value='declaration';task.value='';runtimeTarget.value='';planAvailable.value=false;targetCount.value=0;
  }
  codingRequest++;checkRequest++;codingState.value='unknown';checkState.value='unknown';
  encoderRows.value=[];ruleVersions.value=[];capabilityQuery.value='';
  resetProposal();checks.value=[];savedFeedback.value="";selected.value=d;lifecycleQuery.value='';relationQuery.value='';resourceQuery.value='';contractQuery.value='';entryDetail.value=undefined;entryQuery.value='';entryPage.value=1;await run(async()=>{
  if(props.platform){[tenants.value,grants.value,pageEditor.value]=await Promise.all([props.api.tenants(),props.api.grants(d.objectType),props.api.pageRelationships(d.objectType)]);tenant.value='';}
  else {const [config,options]=await Promise.all([props.api.configuration(d.objectType),Promise.all(d.operations.filter(a=>a.interaction.capabilities.map(c=>c.service).includes('WORKFLOW')).map(async a=>[a.operationCode,await props.api.workflows(d.objectType,a.operationCode)] as const))]);revision.value=config.revision;published.value=config.publishedVersion;bindings.value=config.bindings;baseline.value=JSON.stringify(config.bindings);workflows.value=Object.fromEntries(options);}
  if(!props.platform)printScenes.value=Object.fromEntries(await Promise.all(d.operations.filter(a=>a.interaction.capabilities.map(c=>c.service).includes('PRINT')).map(async a=>[a.operationCode,await props.api.scenes(d.objectType,a.operationCode)] as const)));
  dialog.value=true;
  // 默认展示当前对象真实检查结果；检查失败不阻止配置弹窗打开，也不伪装为已就绪。
  if(!props.platform){
    // 与能力页共用服务端授权的只读接口，发布权限不能表示读取权限。
    if(d.codingFields?.length)void readCoding(d.objectType);
    try{await readChecks(d.objectType);}catch(e){await setErrorFeedback(error,props.errorText(e));}}
});}
async function activate(row:(typeof rows.value)[number]){
  try{await ElMessageBox.confirm(t(row.enabled?'businessObject.disableConfirm':'businessObject.enableConfirm'),t(row.enabled?'businessObject.disable':'businessObject.enable')+' · '+name(row.descriptor),{type:'warning'});}catch{return;}
  await run(async()=>{await props.api.activate(row.descriptor.objectType,row.revision,!row.enabled);await load();});
}
/** 仅向原统一授权接口提交，等待服务器回读后同步概览与表格。 */
async function grant(id:string, enabled:boolean) {
  const object = selected.value;
  if (!object || busy.value || !id) return;
  if (enabled && !grantCandidates.value.some(row => row.id === id)) return;
  if (!enabled) {
    try {
      await ElMessageBox.confirm(t('businessObject.revokeConfirm'),t('businessObject.revoke')+' · '+(tenants.value.find(item=>item.id===id)?.name || id),{type:'warning'});
    } catch { return; }
  }
  if (selected.value !== object || busy.value) return;
  await run(async () => {
    await props.api.grant(object.objectType,id,enabled);
    grantDialog.value = false;
    tenant.value = '';
    const updated = await props.api.grants(object.objectType);
    if (selected.value !== object) return;
    grants.value = updated;
    ElMessage.success(t('businessObject.saved'));
  });
}
function add(){
  const next:Binding={id:crypto.randomUUID(),name:'',definitionId:'',definitionVersion:0,conditions:[],operationCode:'',service:'WORKFLOW',operationId:''};
  // 唯一可选操作可自动填入，流程版本仍须操作者明确选择。
  if(selected.value&&bindable.value.length===1){
    const op=bindable.value[0];
    selectPageOperation(next,selected.value,op.operationId);
    next.name=locale.value.startsWith('zh')?op.nameZh:op.nameEn;
  }
  bindings.value.push(next);
}
/** 策略切换清空旧流程引用，直接提交不得携带隐藏目标。 */
function changeService(b:Binding){b.definitionId=b.service==='WORKFLOW'?'':null;b.definitionVersion=0;b.sceneCode=null;}
async function save(publish=false){if(!selected.value)return;
  const valid=await Promise.all(bindings.value.map(b=>new Promise<boolean>(resolve=>{
    const form=bindingForms.get(b.id);if(!form){resolve(false);return;}
    void form.validate(ok=>{resolve(ok);}).catch(()=>{resolve(false);});
  })));if(valid.some(v=>!v)){error.value=t('businessObject.required');return;}
  if(bindings.value.some(b=>!hasPageOperation(b,selected.value!))){error.value=t('businessObject.selectPageOperation');return;}
  if(!bindings.value.length||bindings.value.some(b=>!b.name.trim()||(b.service==='WORKFLOW'&&!b.definitionId)||(b.service==='PRINT'&&!b.sceneCode)||b.conditions.some(c=>!c.field||!c.value.trim()))){error.value=t('businessObject.required');return;}
  await run(async()=>{const type=selected.value!.objectType;await props.api.save(type,revision.value,bindings.value);
    let config=await props.api.configuration(type);revision.value=config.revision;
    if(publish){await props.api.publish(type,revision.value);config=await props.api.configuration(type);revision.value=config.revision;published.value=config.publishedVersion;}
    baseline.value=JSON.stringify(bindings.value);checks.value=[];checkState.value='unknown';checkRequest++;savedFeedback.value=t(publish?'businessObject.published':'businessObject.saved');ElMessage.success(savedFeedback.value);
  });}
/** 下拉展开时刷新兼容发布版本，保留绑定草稿，避免流程发布后仍显示旧的空候选。 */
async function refreshWorkflowOptions(operationCode:string){
 if(!selected.value||!operationCode)return;
 const current=selected.value;
 try{
   const options=await props.api.workflows(current.objectType,operationCode);
   if(current===selected.value)workflows.value={...workflows.value,[operationCode]:options};
 }
 catch(e){await setErrorFeedback(error,props.errorText(e));}
}
/**
 * 下拉正常只展示名字与版本；同名且同版本使用完整标识消除歧义，实际值始终保留精确引用。
 */
function workflowLabel(code:string,w:{name:string;id:string;version:number}){
  const ambiguous=workflows.value[code]?.some(other=>other.name===w.name&&other.version===w.version&&other.id!==w.id);
  return w.name+' · v'+w.version+(ambiguous?' · '+w.id:'');
}
function workflowSelect(b:Binding,value:string){const w=(workflows.value[b.operationCode]||[]).find(w=>`${w.id}:${w.version}`===value);b.definitionId=w?.id||'';b.definitionVersion=w?.version||0;}
function operators(field:string){return selected.value?.fields.find(f=>f.key===field)?.type==='NUMBER'?['EQ','NE','GT','GE','LT','LE']:['EQ','NE'];}
/** 创建入口带回跳信息；绑定草稿保存后再离开，流程仍需人工校验和发布。 */
async function createWorkflow(operationCode:string){
  const capability=selected.value?.operations.find(a=>a.operationCode===operationCode)?.interaction.capabilities.find(c=>c.service==='WORKFLOW');if(!capability)return;if(bindings.value.length||hasProposal.value){try{await ElMessageBox.confirm(t('businessObject.leaveConfiguration'),t('businessObject.createWorkflow'),{type:'warning'});}catch{return;}}dialog.value=false;await router.push({path:'/workflow/designer',query:{objectType:selected.value?.objectType,entryCapability:capability.reference,returnTo:'/business-objects/workbench',create:'1'}});}
onMounted(async()=>{await load();const type=router.currentRoute.value.query.type;if(!props.platform&&typeof type==='string'){const item=rows.value.find(row=>row.descriptor.objectType===type);if(item)await open(item.descriptor);}});

/** 分区导航只改变当前工作区，不重新读取或丢弃业务绑定。 */
const guide=(key:string)=>t('businessObject.guide.'+key);
const task=ref(''),runtimeTarget=ref(''),planAvailable=ref(false),targetCount=ref(0);
const bindable=computed(()=>selected.value?pageOperations(selected.value):[]);
const onlyWorkflow=computed(()=>bindable.value.length>0&&bindable.value.every(op=>
  op.interaction.capabilities.length===1&&op.interaction.capabilities[0].service==='WORKFLOW'));
/** 平台与租户各自保留分组语义，所有分组直接可见。 */
const catalogGroups = [
  ['declaration','governance','pages'],
  ['model','capabilities','operations','relations','lifecycle'],
  ['dataAccess','checks']
];
/** 导航与内容标题共享平台用语，不改变租户端的治理文案。 */
function catalogLabel(key:string) {
  const labels:Record<string,string> = {
    declaration:'overview', governance:'grantsTitle', pages:'entriesTitle',
    dataAccess:'accessTitle', operations:'definitionTitle'
  };
  return labels[key] ? guide(labels[key]) : t('businessObject.studio.'+key);
}
/** 租户定义区仅保留对象结构与直接编辑，检查和运行记录由各自工作区承载。 */
const groups=computed(()=>[
  ['declaration','model','capabilities',...(modes.value.length?['configuration']:[])],
  ['dataAccess','relations','operations','lifecycle','pages']
]);
/** 从实际装配契约生成任务，不能从对象名称推断执行权限。 */
const modes=computed(()=>[
  ...(bindable.value.length?[onlyWorkflow.value?'workflow':'binding']:[]),
  ...(runtimeTarget.value?['arrival']:[]),
  ...(planAvailable.value?(runtimeTarget.value?['parallel']:['parallel','creation']):[])
]);
const currentMode=computed(()=>modes.value.includes(task.value)?task.value:modes.value[0]);
const isBinding=computed(()=>['binding','workflow'].includes(currentMode.value));
const tasks=['grants','entries','access','definition'];
/** 两个管理域共用统计导航，租户只展示当前对象可见的数据，不读取平台授权记录。 */
const overviewCounts = computed(() => {
  const object = selected.value;
  if (!object) return [];
  const common = [
    { key: 'model', count: object.fields.length },
    { key: 'operations', count: object.operations.length }
  ];
  const extra = props.platform
    ? [
        { key: 'governance', count: activeGrants.value.length },
        { key: 'pages', count: pageEditor.value.candidates.filter(entry => entryEnabled(entry.operationId)).length }
      ]
    : [{ key: 'capabilities', count: capabilityRows.value.length }];
  return [...common, ...extra].map(item => ({
    ...item,
    label: props.platform ? guide('count_' + item.key) : t('businessObject.studio.' + item.key)
  }));
});

function showPlans(supported:boolean,count:number){planAvailable.value=supported;targetCount.value=count;}
/** 在同一个详情内切换，避免重新加载或误提交其他编辑区。 */
function navigate(key:string){
  if(!props.platform){
    if(key==='history'){changeSurface('tracking');return;}
    if(key==='diagnose'){goStep(3);return;}
    surface.value='definition';step.value=1;expanded.value=false;scene.value=key;
    activeNode.value=({fields:'root',access:'security',coding:'code',workflow:'flow',binding:'flow',arrival:'arrival',creation:'creation',parallel:'parallel',lifecycle:'outcome0',operations:'ops'} as Record<string,string>)[key]??'root';
    canvas.value?.selectLayer(key==='parallel'?'downstream':key==='fields'?'resources':'business');
  }
  const pages:Record<string,string>={grants:'governance',entries:'pages',access:'dataAccess',definition:'operations',
    fields:'model',coding:'capabilities',diagnose:'checks',history:'governance'};
  if(modes.value.includes(key)){task.value=key;detailTab.value='configuration';}
  else detailTab.value=pages[key]??key;

}
function taskHint(key:string){
  if(key==='workflow'||key==='binding'){
    if(!bindings.value.length)return guide(onlyWorkflow.value?'firstWorkflow':'firstBinding');
    return t('businessObject.guide.bound',{count:bindings.value.length,version:published.value});
  }
  if(['creation','parallel'].includes(key)&&!targetCount.value)return guide('needsTarget');
  return guide(key+'Hint');
}
function editorTab(key:string){
  return detailTab.value==='configuration'&&key!==currentMode.value?'idle':detailTab.value;
}

const surface=ref('definition'),step=ref(0),scene=ref(''),activeNode=ref(''),expanded=ref(false);
const canvas=ref<InstanceType<typeof RelationCanvas>>();
const actionEditor=ref<InstanceType<typeof OperationPlanEditor>>();
const syncEditor=ref<InstanceType<typeof CreationPlanEditor>>();
const runtimeEditor=ref<InstanceType<typeof StudioRuntime>>();
const tr=(key:string)=>t('businessObject.journey.'+key);
const icons:Record<string,PlatformIconName>={configuration:'edit',workflow:'workflow',binding:'link',arrival:'briefcase',coding:'edit',
  grants:'user',entries:'monitor',definition:'branch',declaration:'layers',governance:'organization',
  pages:'monitor',model:'layers',capabilities:'link',operations:'branch',relations:'organization',
  lifecycle:'history',dataAccess:'shield',checks:'search',fields:'layers',access:'shield',diagnose:'search',history:'history',parallel:'branch',creation:'organization'};
const canvasOpen=computed(()=>surface.value==='definition'&&step.value===1);
const previewOpen=computed(()=>surface.value==='definition'&&step.value===2);
const journey=computed<Journey|undefined>(()=>{
  const d=selected.value;
  if(!d)return;
  const first=bindings.value[0];
  const flow=first&&workflows.value[first.operationCode]?.find(w=>w.id===first.definitionId&&w.version===first.definitionVersion);
  return {descriptor:d,name:name(d),zh:locale.value.startsWith('zh'),modes:modes.value,bindings:bindings.value,
    flowLabel:bindings.value.length>1?t('businessObject.journey.bindings',{count:bindings.value.length}):
      flow?workflowLabel(first.operationCode,flow):first?.name??'',
    arrival:runtimeEditor.value?.mode??'OFF',arrivalField:runtimeEditor.value?.trigger??'',target:runtimeTarget.value,
    relations:objectRelations.value,prerequisites:runtimeEditor.value?.prerequisites,nodeNames:actionEditor.value?.nodeNames,preparation:actionEditor.value?.preparation,
    branches:actionEditor.value?.branches??[],trigger:actionEditor.value?.trigger??'create',invalid:actionEditor.value?.invalid??'',
    synchronous:syncEditor.value?.type??'',creationValid:syncEditor.value?.valid??false,
    creationMapping:syncEditor.value?.mapping??{},codeSuffix:syncEditor.value?.codeSuffix??'',nameSuffix:syncEditor.value?.nameSuffix??''};
});
// 平台目录和租户配置共用侧栏，画布与预演使用完整内容宽度。
const showMenu=computed(()=>surface.value==='definition' && step.value===0);

/** 切换工作区只改变展示状态，共用的编辑器和待发布草稿始终保留。 */
function changeSurface(value:string){
  surface.value=value;
  expanded.value=false;
  step.value=0;
  detailTab.value=value==='definition'?'declaration':value==='review'?'checks':'governance';
}

/** 在统一配置区内直接切换详情，避免统计入口与菜单选择不一致。 */
function openOverviewDetail(key:string){
  detailTab.value=key;
}

/** 从当前编辑项进入画布，预演返回时沿用画布选择，不提交业务变更。 */
function goStep(i:number){
  if(i===3){changeSurface('review');return;}
  if(i===0){
    if(surface.value!=='definition')changeSurface('definition');
    else {step.value=0;expanded.value=false;}
    return;
  }
  if(i===1){
    if(previewOpen.value){step.value=1;return;}
    const current:Record<string,string>={
      model:'fields',dataAccess:'access',configuration:currentMode.value,
      capabilities:selected.value?.codingFields?.length?'coding':'fields',
      lifecycle:'lifecycle',operations:'operations'
    };
    const target=showMenu.value?current[detailTab.value]:scene.value;
    navigate(target||modes.value[0]||'fields');
    return;
  }
  surface.value='definition';step.value=2;
}
/** 画布选择不创建业务事实，分支索引只用于打开已有表单。 */
function pickNode(node:RelationNode){
  const layer=canvas.value?.currentLayer();
  navigate(node.scene);activeNode.value=node.id;
  if(layer)canvas.value?.selectLayer(layer);
  if(node.index!=null)actionEditor.value?.selectBranch(node.index);
}
const releasing=ref(false),receipt=ref<string[]>([]);
function connectNode(type:string){
 if(runtimeTarget.value&&type===runtimeTarget.value){navigate('arrival');runtimeEditor.value?.connect();activeNode.value='arrival';return;}
 const editor=actionEditor.value;
 if(!editor||editor.branches.length>=8||!editor.targets.some(x=>x.type===type))return;
 navigate('parallel');editor.connect(type);activeNode.value='branch'+editor.selected;
}
/** 同一对象所有待发布草稿只提交一次，服务端负责整个事务，回读失败禁止重放。 */
const queue=computed(()=>{
 const jobs:{label:string;codes:string[];valid:boolean}[]=[];
 const a=actionEditor.value,c=syncEditor.value,r=runtimeEditor.value;
 if(bindingChanged.value)jobs.push({label:guide(onlyWorkflow.value?'workflow':'binding'),codes:['BusinessObject.save','BusinessObject.publish'],
 valid:!!bindings.value.length&&!reviewItems.value.some(i=>i.label===tr('unbound'))&&bindings.value.every(b=>b.conditions.every(x=>x.field&&x.value.trim()))});
 if(c&&creationDirty.value)jobs.push({label:guide('creation')+' → '+c.type,codes:['BusinessObject.publishCreation'],valid:c.valid&&!c.loading});
 if(a&&operationsDirty.value)jobs.push({label:guide('parallel')+' · '+a.pending.join(', '),codes:['BusinessObject.publishOperations'],
 valid:!a.busy&&a.allValid});
 if(r?.changed)jobs.push({label:guide('arrival')+' · '+tr(r.mode)+' '+r.trigger,codes:['BusinessObject.configureStudio'],valid:!r.busy&&(r.mode!=='AUTO'||!!r.trigger)});
 return jobs;
});
const readyRelease=computed(()=>!!queue.value.length&&!!props.allowed?.("BusinessObject.release")&&!busy.value&&queue.value.every(j=>j.valid&&j.codes.every(k=>props.allowed?.(k))));
async function releaseAll(){
 if(releasing.value||!readyRelease.value)return;
 const object=selected.value,jobs=queue.value;
 releasing.value=true;
 try{
  await ElMessageBox.confirm(jobs.map(j=>j.label).join(' → ')+'。 '+tr('reviewHint'),tr('releaseAll'),{type:'warning'});
  if(!readyRelease.value||queue.value!==jobs||object!==selected.value)return;
  if(!object||!dialog.value)return;
  receipt.value=[];
  const body={revision:revision.value,bindings:bindingChanged.value?bindings.value:undefined,
    creation:creationDirty.value?syncEditor.value?.buildRule():undefined,
    operations:actionEditor.value?.buildPlans()??[],
    link:runtimeEditor.value?.changed?runtimeEditor.value.buildLink():undefined};
  await props.api.release(object.objectType,body);
  if(selected.value!==object||!dialog.value)return;
  receipt.value=jobs.map(job=>tr('doneJob')+' · '+job.label);
  if(body.bindings){
    const config=await props.api.configuration(object.objectType);
    revision.value=config.revision;published.value=config.publishedVersion;bindings.value=config.bindings;baseline.value=JSON.stringify(config.bindings);
  }
  if(body.creation)await syncEditor.value?.refresh();
  if(body.operations.length)await actionEditor.value?.refresh();
  if(body.link)await runtimeEditor.value?.refresh();
  await readChecks(object.objectType);
 }catch(e){if(e!=='cancel'&&e!=='close'){receipt.value.push(tr('releaseStopped'));ElMessage.error(props.errorText(e));}}
 finally{releasing.value=false;}
}
const reviewItems=computed(()=>{
  const items:{key:string;label:string}[]=[];
  if(bindable.value.length&&(!bindings.value.length||bindings.value.some(b=>!b.name.trim()||
    !selected.value||!hasPageOperation(b,selected.value)||b.service==='WORKFLOW'&&!b.definitionId||
    b.service==='PRINT'&&!b.sceneCode)))items.push({key:onlyWorkflow.value?'workflow':'binding',label:tr('unbound')});
  if(operationsDirty.value)items.push({key:'parallel',label:actionEditor.value?.invalid||tr('unpublished')});
  if(creationDirty.value)items.push({key:'creation',label:syncEditor.value?.valid?tr('unpublished'):tr('chooseTarget')});
  if(runtimeEditor.value?.mode==='AUTO'&&!runtimeEditor.value.trigger)items.push({key:'arrival',label:tr('missingDate')});
  if(bindingChanged.value)items.push({key:onlyWorkflow.value?'workflow':'binding',label:t('businessObject.studio.unsaved')});
  return items;
});
const statusText=(key:string)=>t('businessObject.configSummary.'+key);
/** 只汇总已返回的检查，不把缺项、加载失败或草稿当作已生效。 */
const checkSummary=computed(()=>summarizeChecks(checks.value));
const failedChecks=computed(()=>checkSummary.value.outstanding);
/** 配置未完成和未检查保留独立提示，不能将不适用涂成失败。 */
function checkTone(status:CheckStatus){
  if(status==='PASSED')return 'success';
  if(status==='FAILED')return 'danger';
  return status==='PENDING_CONFIGURATION'?'warning':'info';
}
const failedOperations=computed(()=>readinessRows.value
  .filter(row=>failedChecks.value.some(check=>check.operationCode===row.operationCode))
  .map(row=>row.name));
/** 概览限制长名单，全部检查仍可在检查与发布逐项查看。 */
const failureSummary=computed(()=>{
  const names=failedOperations.value;
  const items=names.slice(0,3).join(' / ');
  return names.length>3?t('businessObject.configSummary.more',{items,count:names.length}):items;
});
const checkLabel=computed(()=>checkState.value!=='loaded'?statusText(checkState.value):
  !checks.value.length?statusText('unknown'):!checkSummary.value.total?statusText('noApplicable'):
  t('businessObject.configSummary.result',{passed:checkSummary.value.passed,total:checkSummary.value.total}));
/** 使用各编辑器的服务端快照，与当前会话待发布任务分开展示。 */
const configurationRows=computed(()=>{
  const rows:{key:string;label:string;state:string;detail:string;tab:string;mode?:string}[]=[];
  const add=(key:string,state:string,detail:string,tab:string,mode?:string)=>{
    rows.push({key,label:statusText(key),state,detail,tab,mode});
  };
  const result=(loaded:boolean,failed:unknown,busy:boolean)=>busy?'loading':failed?'failed':loaded?'loaded':'unknown';
  const runtime=runtimeEditor.value,info=runtime?.overview;
  const runtimeState=result(!!info,runtime?.error,!!runtime?.busy);
  add('fields',runtimeState==='loaded'?(info?.fields.length?'configured':'empty'):runtimeState,info?.fields.join('、')??'','model');
  if(selected.value?.codingFields?.length){
    const list=encoderRows.value;
    add('coding',codingState.value!=='loaded'?codingState.value:!list.length?'empty':list.every(r=>r.enabled)?'enabled':list.some(r=>r.enabled)?'partial':'disabled',
      list.map(r=>r.name+' · '+r.field+' → '+r.ruleKey+' v'+r.ruleVersion+' ('+statusText(r.enabled?'enabled':'disabled')+')').join(' / '),'capabilities');
  }
  if(bindable.value.length||bindings.value.length){
    add('bindings',bindingChanged.value?'modified':!bindings.value.length?'empty':'configured',
      bindings.value.map(b=>[b.name||statusText('unnamed'),t('businessObject.services.'+b.service),b.operationId||b.operationCode,b.sceneCode].filter(Boolean).join(' · ')).join(' / '),
      bindable.value.length?'configuration':'governance',onlyWorkflow.value?'workflow':'binding');
  }
  if(info?.target)add('arrival',runtimeState!=='loaded'?runtimeState:info.mode==='OFF'?'disabled':'enabled',info.target+' · '+tr(info.mode),'configuration','arrival');
  const editor=actionEditor.value,plans=editor?.overview;
  const planState=result(!!plans,editor?.error,!!editor?.busy);
  if(editor?.supported!==false && (planAvailable.value||planState!=='loaded'))add('parallel',planState!=='loaded'?planState:!plans?.length?'empty':plans.every(p=>p.enabled)?'enabled':plans.some(p=>p.enabled)?'partial':'disabled',
    plans?.map(p=>p.trigger+' · '+statusText(p.enabled?'enabled':'disabled')+' · '+t('businessObject.configSummary.branches',{count:p.count})).join(' / ')??'','configuration','parallel');
  if(modes.value.includes('creation')){
    const editor=syncEditor.value,rule=editor?.overview;
    const state=result(!!rule,editor?.error,!!editor?.loading);
    add('creation',state!=='loaded'?state:!rule?.target?'empty':rule.enabled?'enabled':'disabled',rule?.target??'','configuration','creation');
  }
  return rows;
});
/** 复用左侧导航与模式选择，避免打开第二份配置表单。 */
function openConfiguration(row:typeof configurationRows.value[number]){
  if(row.tab==='governance'){changeSurface('tracking');return;}
  if(row.mode)task.value=row.mode;
  detailTab.value=row.tab;
}
const baseline=ref('[]');
const fieldFilter=ref('');
const extension=ref('');
const targetType=ref('');
const targetOperation=ref('');
const sourceField=ref('');
const targetField=ref('');
const outcome=ref('');
const target=computed(()=>rows.value.find(r=>r.descriptor.objectType===targetType.value)?.descriptor);
/** 只筛选当前对象的事实字段声明，不影响提案映射选择或概览总数。 */
const modelFields = computed(() => {
  const fields = selected.value?.fields ?? [];
  const query = fieldFilter.value.trim().toLowerCase();
  if (!query) return fields;
  return fields.filter(field => [field.nameZh, field.nameEn, field.key, field.type, field.unit]
    .some(value => value?.toLowerCase().includes(query)));
});

const entries=computed(()=>selected.value?.operations.flatMap(op=>[
  ...(op.pageOperation?[{operationId:op.operationId,...op.pageOperation}]:[]),
  ...(op.aliases??[]).map(a=>({operationId:a.operationId,...a.pageOperation}))
])??[]);
/** 追踪仍由原操作接口按租户和目标授权重读，不接受外部地址。 */
async function inspectImpact(id:string){
  if(!id||!actionEditor.value||actionEditor.value.busy)return;
  navigate('history');
  await actionEditor.value.inspect(id);
}
/** 正反方向读取同一服务端声明，当前账号看不到的对象不进入画布。 */
const objectRelations=computed(()=>selectedCatalogRow.value?.relations??[]);
const relationQuery = ref('');
const resourceQuery = ref('');
const relationText = (key:string) => t('businessObject.relation.' + key);

/** 只使用当前可见目录回填名称。关系两端的编码和版本始终取自原关系声明。 */
const relationRows = computed(() => {
  const names = new Map(rows.value.map(({descriptor}) => [descriptor.objectType, name(descriptor)]));
  const query = relationQuery.value.trim().toLowerCase();
  return objectRelations.value.map(edge => ({
    ...edge, sourceName:names.get(edge.source), targetName:names.get(edge.target)
  })).filter(edge => {
    const def = edge.definition;
    return !query || [edge.source, edge.sourceName, edge.target, edge.targetName,
      edge.authorizedOperation, edge.writeOwner, def.keySource, def.kind, relationText(def.kind),
      relationText(def.cardinality), relationText(def.required ? 'required' : 'optional'),
      relationText(def.withdrawal)].some(value => value?.toLowerCase().includes(query));
  });
});

/** 复用权限声明的同域父资源解析，搜索不改变对象编排或权限依据。 */
const resourceRows = computed(() => {
  const query = resourceQuery.value.trim().toLowerCase();
  return scopeResources.value.filter(row => !query || [
    row.resource, row.nameZh, row.nameEn, row.parentResource, row.parent?.nameZh,
    row.parent?.nameEn, row.scope, row.scope && relationText(row.scope)
  ].some(value => value?.toLowerCase().includes(query)));
});

const transitions=computed(()=>selected.value?declaredOutcomes(selected.value):[]);
const lifecycleQuery = ref('');
/** 仅为展示补充操作名称，保留原始回执和终态，避免搜索改变设计提案的来源。 */
const lifecycleRows = computed(() => {
  const operations = new Map(selected.value?.operations.map(op => [op.operationId, op]));
  const query = lifecycleQuery.value.trim().toLowerCase();
  return transitions.value.map(row => {
    const operation = operations.get(row.operation);
    const label = locale.value.startsWith('zh') ? operation?.nameZh : operation?.nameEn;
    return {...row, label};
  }).filter(row => !query || [row.label, row.operation, row.reference, row.result,
    row.state === '—' ? guide('stateMissing') : row.state
  ].some(value => value?.toLowerCase().includes(query)));
});

const bindingChanged=computed(()=>!props.platform&&JSON.stringify(bindings.value)!==baseline.value);
/** 设计提案只引用当前有权查看的目录键，不获得执行权限，不进入保存或发布的请求体。 */
const proposal=computed(()=>({
  objectType:selected.value?.objectType,version:selected.value?.version,
  extension:extension.value.trim()||undefined,
  source:transitions.value.find(row=>JSON.stringify(row)===outcome.value),
  target:targetType.value||undefined,operation:targetOperation.value||undefined,
  mapping:sourceField.value||targetField.value?[sourceField.value,targetField.value]:undefined
}));
const creationDirty=ref(false);
const operationsDirty=ref(false);
const hasProposal=computed(()=>!!(runtimeEditor.value?.changed||operationsDirty.value||creationDirty.value||extension.value.trim()||targetType.value||sourceField.value||outcome.value));
const issues=computed(()=>{
  const result:string[]=[];
  if(extension.value.trim()) result.push(selected.value?.fields.some(f=>f.key===extension.value.trim())?'duplicate':'review');
  if(targetType.value||sourceField.value||outcome.value){
    if(!outcome.value||!targetOperation.value||!targetField.value||!sourceField.value)result.push('incomplete');
    else if(selected.value?.fields.find(f=>f.key===sourceField.value)?.type!==target.value?.fields.find(f=>f.key===targetField.value)?.type)result.push('mismatch');
    result.push('unverified');
  }
  return result;
});
/** 目标对象变化后，旧操作及字段不能跨对象沿用。 */
function clearTarget(){
  targetOperation.value='';
  targetField.value='';
  // 清空关联对象后映射表单隐藏，不能继续输出看不见的旧映射。
  if(!targetType.value){sourceField.value='';outcome.value='';}
}
const proposalText = computed(() => JSON.stringify(proposal.value, null, 2));
/** 仅在用户主动点击时复制当前只读预览，不提交配置或调用目标操作。 */
async function copyProposal() {
  try {
    await navigator.clipboard.writeText(proposalText.value);
    ElMessage.success(guide('proposalCopied'));
  } catch {
    ElMessage.error(guide('proposalCopyFailed'));
  }
}
function resetProposal(){operationsDirty.value=false;creationDirty.value=false;clearTarget();extension.value='';targetType.value='';sourceField.value='';outcome.value='';fieldFilter.value='';}
/** 离开前保护绑定草稿和临时提案，已单独提交的编码不在此回滚。 */
async function closeDetail(){
  if(busy.value)return;
  if(bindingChanged.value||hasProposal.value){
    try{await ElMessageBox.confirm(t('businessObject.studio.discard'),t('businessObject.studio.back'),{type:'warning'});}catch{return;}
  }
  dialog.value=false;
}
</script>
<template>
  <div class="management-page">
  <BusinessWorkspace v-if="!dialog || !selected" :title="t(platform?'businessObject.platformTitle':'businessObject.title')">
    <template #feedback><FloatingError v-if="error && !dialog" :title="error" scope="error" type="error" :closable="false"><el-button v-operation="platform ? 'BusinessObject.catalog' : 'BusinessObject.tenantCatalog'" text @click="load">{{t('businessObject.refresh')}}</el-button></FloatingError></template>
    <template #search>
      <div class="management-filter">
        <el-form v-if="registryOpen" inline @submit.prevent>
          <el-form-item :label="t('businessObject.search')">
            <el-input v-model="registrySearch" clearable :placeholder="t('businessObject.directorySearch')"/>
          </el-form-item>
          <el-button @click="registryOpen=false;registryRows=[];registrySearch=''">{{t('businessObject.studio.back')}}</el-button>
        </el-form>
        <el-form v-else inline @submit.prevent="applyFilters">
          <el-form-item :label="t('businessObject.search')">
            <el-input v-model="searchFilters.keyword" clearable />
          </el-form-item>
          <el-form-item :label="t('businessObject.category')">
            <el-select v-model="searchFilters.category" class="object-filter-select" clearable :placeholder="t('businessObject.allCategories')">
              <el-option v-for="category in categories" :key="category" :label="t('businessObject.categories.' + category)" :value="category" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('businessObject.state')">
            <el-select v-model="searchFilters.state" class="object-filter-select" clearable :placeholder="t('businessObject.allStatuses')">
              <el-option v-for="state in states" :key="state" :label="t('businessObject.' + state)" :value="state" />
            </el-select>
          </el-form-item>
          <div class="management-filter-actions">
            <el-button type="primary" native-type="submit"><AppIcon name="search" :size="16" class="mr-1" />{{t('administration.search')}}</el-button>
            <el-button @click="resetFilters"><AppIcon name="refresh" :size="16" class="mr-1" />{{t('businessObject.reset')}}</el-button>
          </div>
        </el-form>
      </div>
    </template>
    <template #data>
      <ManagementTable v-if="registryOpen" :title="t('businessObject.registry.title')" :rows="registryFiltered"
        :columns="registryColumns" :loading="busy" embedded @refresh="loadRegistry">
        <template #titleHelp><InfoHint :content="t('businessObject.registry.hint')"/></template>
        <template #name="{row}">{{locale.startsWith('zh')?row.nameZh:row.nameEn}}</template>
        <template #state="{row}"><el-tag :type="row.state==='INSTALLED'?'info':'warning'">{{t('businessObject.registry.'+row.state)}}</el-tag></template>
        <template #references="{row}">
          <el-select v-if="row.references.length" filterable :placeholder="t('businessObject.directoryConsumers')"
            :model-value="undefined" @change="index=>followReference(row.references[index].type,row.references[index].contract)">
            <el-option v-for="(ref,index) in row.references" :key="index" :value="index"
              :label="ref.operation+' @'+ref.version+' · '+ref.contract+' @'+ref.contractVersion"/>
          </el-select>
          <span v-else>{{t('businessObject.registry.unbound')}}</span>
        </template>
        <template #empty><el-empty :description="t('businessObject.empty')"/></template>
      </ManagementTable>
      <ManagementTable v-else :title="t(platform?'businessObject.platformTitle':'businessObject.title')" :rows="paged" :columns="columns" :loading="loading" :busy="busy" embedded @refresh="load">
      <template #actions><el-button v-operation="platform?'BusinessObject.capabilities':'BusinessObject.tenantCapabilities'"
        :loading="busy" @click="loadRegistry">{{t('businessObject.registry.title')}}</el-button></template>
      <template v-if="platform" #titleHelp><InfoHint :content="t('businessObject.catalogBoundary')" /></template>
      <template #objectType="{row}">{{row.descriptor.objectType}}</template><template #name="{row}">{{name(row.descriptor)}}</template><template #module="{row}">{{row.descriptor.module}}</template><template #version="{row}">{{row.descriptor.version}}</template>
      <template #state="{row}"><el-tag class="app-status-tag" :type="row.enabled?'success':'info'">{{t(row.enabled?'businessObject.enabled':'businessObject.disabled')}}</el-tag></template>
      <template #category="{row}"><el-tag type="info">{{t('businessObject.categories.'+row.descriptor.category)}}</el-tag></template>
      <template #operations="{row}"><el-button link type="primary" :disabled="busy" v-operation="platform ? 'BusinessObject.relationships' : 'BusinessObject.configuration'" @click="open(row.descriptor)">{{t(platform?'businessObject.viewDetails':'businessObject.guide.open')}}</el-button><el-button v-operation="'BusinessObject.state'" v-if="platform" link :type="row.enabled?'danger':'primary'" :disabled="busy" @click="activate(row)">{{t(row.enabled?'businessObject.disable':'businessObject.enable')}}</el-button></template>
      <template #empty><el-empty :description="t('businessObject.empty')" /></template>
      <template #pagination><AppPagination v-model:current-page="page" v-model:page-size="size" :total="filtered.length" layout="total, sizes, prev, pager, next" @size-change="page=1" /></template>
    </ManagementTable></template>
  </BusinessWorkspace>
  <TabbedDetailTemplate v-else master-data system-last :class="{'catalog-detail':showMenu}">
    <template #header>
      <PageHeader :title="name(selected)" always-show-title :back-disabled="busy" :back-label="t('businessObject.studio.back')" @back="closeDetail">
        <template v-if="platform" #actions>
          <el-button @click="objectInfoOpen=true">
            <AppIcon name="information" :size="18"/><span>{{guide('objectInfo')}}</span>
          </el-button>
        </template>
        <template #meta>
          <el-tag effect="plain" class="catalog-object-code">{{selected.objectType}}</el-tag>
          <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
            {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
          </el-tag>
          <el-tag type="info" :title="t('businessObject.contractVersion')">v{{selected.version}}</el-tag>
          <el-tag v-if="bindingChanged" type="warning">{{t('businessObject.studio.unsaved')}}</el-tag>
        </template>
      </PageHeader>
    </template>
    <template #content>
      <ManagedDialog v-if="platform" v-model="objectInfoOpen" :title="guide('objectInfo')" :width="520">
        <el-descriptions :column="1" class="catalog-readonly">
          <el-descriptions-item :label="t('businessObject.name')">{{name(selected)}}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.code')">{{selected.objectType}}</el-descriptions-item>
          <el-descriptions-item v-if="selectedCatalogRow" :label="t('businessObject.state')">
            <el-tag class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
              {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.module')">{{selected.module}}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.category')">{{t('businessObject.categories.'+selected.category)}}</el-descriptions-item>
          <el-descriptions-item :label="t('businessObject.contractVersion')">{{selected.version}}</el-descriptions-item>
        </el-descriptions>
      </ManagedDialog>
      <FloatingError v-if="error" :title="error" scope="error" type="error" :closable="false" />
      <el-alert v-if="savedFeedback" :title="savedFeedback" type="success" :closable="false" />
      <el-card v-if="!platform && showMenu" shadow="never" class="detail-section detail-profile-form">
        <template #header>
          <div class="detail-section-heading"><h2>{{guide('objectInfo')}}</h2></div>
        </template>
        <dl class="detail-field-grid m-0">
          <div class="detail-readonly-field"><dt>{{t('businessObject.code')}}</dt><dd>{{selected.objectType}}</dd></div>
          <div class="detail-readonly-field">
            <dt>{{t('businessObject.state')}}</dt>
            <dd>
              <el-tag v-if="selectedCatalogRow" class="app-status-tag" :type="selectedCatalogRow.enabled ? 'success' : 'info'">
                {{t(selectedCatalogRow.enabled ? 'businessObject.enabled' : 'businessObject.disabled')}}
              </el-tag>
              <span v-else>{{statusText('unknown')}}</span>
            </dd>
          </div>
          <div class="detail-readonly-field"><dt>{{t('businessObject.name')}}</dt><dd>{{name(selected)}}</dd></div>
          <div class="detail-readonly-field"><dt>{{t('businessObject.module')}}</dt><dd>{{selected.module}}</dd></div>
          <div class="detail-readonly-field"><dt>{{t('businessObject.category')}}</dt><dd>{{t('businessObject.categories.'+selected.category)}}</dd></div>
          <div class="detail-readonly-field"><dt>{{t('businessObject.contractVersion')}}</dt><dd>{{selected.version}}</dd></div>
        </dl>
      </el-card>
      <div class="journey-shell" :inert="releasing" v-loading="releasing">
      <div v-if="!platform" class="journey-top">
        <el-radio-group :model-value="surface"  :aria-label="tr('area')" @change="changeSurface(String($event))" class="journey-areas">
          <el-radio-button v-for="key in ['definition','review','tracking']" :key="key" :value="key">{{tr(key)}}</el-radio-button>
        </el-radio-group>
        <el-button v-if="showMenu" @click="goStep(1)">{{tr('openBoard')}}</el-button>
        <el-tag v-if="creationDirty||operationsDirty" type="warning">{{tr('unpublished')}}</el-tag>
      </div>
      <div class="object-studio" :class="{standalone:!showMenu&&!canvasOpen,'with-canvas':canvasOpen,'canvas-wide':canvasOpen&&expanded}">
        <nav v-if="showMenu" class="studio-menu" :aria-label="t('businessObject.studio.title')">
          <template v-for="(items,i) in (platform ? catalogGroups : groups)" :key="i">
            <strong>{{guide('section'+(platform ? i : i+1))}}</strong>
            <el-button v-for="item in items" :key="item" text :bg="detailTab===item" :type="detailTab===item?'primary':'default'" :aria-current="detailTab===item?'page':undefined" @click="detailTab=item"><AppIcon :name="icons[item]" :size="16"/>{{platform || item==='declaration' ? catalogLabel(item) : t('businessObject.studio.'+item)}}</el-button>
          </template>
        </nav>
        <RelationCanvas v-if="!platform&&journey" v-show="canvasOpen" ref="canvas" :targets="actionEditor?.targets??[]" @connect="connectNode" :journey="journey" :active="activeNode"
          :expanded="expanded" @pick="pickNode" @expand="expanded=!expanded"/>
        <ScenarioPreview v-if="!platform&&journey" v-show="previewOpen" :journey="journey" :scene="scene"/>
        <div v-show="!previewOpen&&!(canvasOpen&&expanded)" class="object-contract-sections" :aria-label="platform ? catalogLabel(detailTab) : undefined">
          <h2 v-if="!platform && detailTab!=='declaration'" class="detail-section-title">{{canvasOpen&&scene&&scene in icons?guide(scene):surface==='review'?tr('review'):surface==='tracking'?tr('tracking'):t('businessObject.studio.'+detailTab)}}</h2>
          <template v-if="surface==='review'">
            <el-alert :closable="false" type="info" :title="tr('reviewHint')"/>
            <div v-for="job in queue" :key="job.codes[0]" class="task-row">
              <strong>{{job.label}}</strong>
              <el-tag v-for="code in job.codes" :key="code" :type="allowed?.(code)?'success':'danger'">{{allowed?.(code)?'✓':'×'}} {{code}}</el-tag>
              <span v-if="!job.valid">{{tr('fixDraft')}}</span>
            </div>
            <el-button v-operation="'BusinessObject.release'" v-if="queue.length"  type="primary" :disabled="!readyRelease||releasing" @click="releaseAll">{{tr('releaseAll')}}</el-button>
            <p v-for="line in receipt" :key="line">{{line}}</p>
            <div v-for="item in reviewItems"  :key="item.key+item.label" class="task-row">
              <div>{{guide(item.key)}} · {{item.label}}</div>
              <el-button link type="primary" @click="navigate(item.key)">{{tr('locate')}}</el-button>
            </div>

          </template>
          <template v-if="detailTab==='configuration'&&!platform">
            <el-radio-group v-if="modes.length>1&&!canvasOpen" :model-value="currentMode" @change="task=String($event)" class="task-switch">
              <el-radio-button v-for="key in modes" :key="key" :value="key">{{guide(key)}}</el-radio-button>
            </el-radio-group>
            <el-empty v-if="!modes.length" :description="guide('noActions')"/>
            <p v-else class="task-hint">{{taskHint(currentMode)}} {{guide(currentMode+'Steps')}}</p>
          </template>
          <OperationPlanEditor ref="actionEditor" v-if="!platform" :key="'operations-'+selected.objectType" :object="selected" :tab="editorTab('parallel')" :api="api" :error-text="errorText" @available="showPlans" @dirty="operationsDirty=$event"/>
          <CreationPlanEditor :summary-visible="detailTab==='declaration' && modes.includes('creation')" ref="syncEditor" v-if="!platform" :key="'creation-'+selected.objectType" :object="selected" :tab="editorTab('creation')" :api="api" :error-text="errorText" @dirty="creationDirty=$event"/>
          <StudioRuntime ref="runtimeEditor" v-if="!platform" :key="selected.objectType" :type="selected.objectType" :tab="editorTab('arrival')" :api="api" :error-text="errorText" @available="runtimeTarget=$event"/>
          <template v-if="detailTab==='declaration'">
            <div v-if="platform" class="task-list scene-grid catalog-grid">
              <div v-for="key in tasks" :key="key" class="task-row">
                <span class="catalog-symbol"><AppIcon :name="icons[key]" :size="20"/></span>
                <div><b>{{guide(key+'Title')}}</b><p>{{guide(key+'Summary')}}</p></div>
                <el-button :link="key!==tasks[0]" type="primary" @click="navigate(key)">{{guide(key+'Action')}}<AppIcon name="arrowRight" :size="17"/></el-button>
              </div>
            </div>
            <template v-if="!platform">
              <el-card shadow="never" class="detail-section catalog-panel">
                <template #header>
                  <div class="detail-section-heading catalog-heading">
                    <h2>{{statusText('title')}}</h2>
                    <el-button @click="changeSurface('review')">{{tr('review')}}</el-button>
                  </div>
                </template>
                <div class="detail-field-grid">
                  <div class="detail-readonly-field"><span>{{t('businessObject.studio.revision')}}</span><b>{{revision<0?statusText('none'):revision}}</b></div>
                  <div class="detail-readonly-field"><span>{{statusText('bindingVersion')}}</span><b>{{published>0?'v'+published:statusText('unpublished')}}</b></div>
                  <div class="detail-readonly-field"><span>{{guide('readinessTitle')}}</span>
                    <el-tag class="app-status-tag" :type="failedChecks.length||checkState==='failed'?'warning':checkSummary.total?'success':'info'">{{checkLabel}}</el-tag>
                    <span v-if="checkSummary.excluded">{{t('businessObject.configSummary.excluded',{count:checkSummary.excluded})}}</span>
                  </div>
                </div>
                <el-alert v-if="queue.length" :closable="false" type="warning" :title="statusText('pending')+' · '+queue.map(job=>job.label).join(' / ')"/>
                <el-alert v-if="failedChecks.length" :closable="false" type="warning" :title="statusText('failedItems')+' · '+failureSummary"/>
              </el-card>
              <el-card shadow="never" class="detail-section catalog-panel">
                <template #header><div class="detail-section-heading"><h2>{{statusText('details')}}</h2></div></template>
                <div v-for="row in configurationRows" :key="row.key" class="task-row">
                  <div><b>{{row.label}}</b><p v-if="row.detail && !['failed','loading'].includes(row.state)">{{row.detail}}</p></div>
                  <el-tag class="app-status-tag" :type="['enabled','configured'].includes(row.state)?'success':['failed','modified','partial'].includes(row.state)?'warning':'info'">{{statusText(row.state)}}</el-tag>
                  <el-button v-if="row.tab!=='configuration'||(row.mode && modes.includes(row.mode))" link type="primary" @click="openConfiguration(row)">{{statusText('view')}}<AppIcon name="arrowRight" :size="16"/></el-button>
                </div>
              </el-card>
            </template>
            <el-card shadow="never" class="catalog-stats">
              <template #header><h2 class="detail-section-title">{{guide('statistics')}}</h2></template>
              <div class="catalog-counts" :class="{'tenant-counts':!platform}">
                <el-button v-for="item in overviewCounts" :key="item.key" text bg @click="openOverviewDetail(item.key)">
                  <span><b>{{item.count}}</b>{{item.label}}</span><AppIcon name="arrowRight" :size="16"/>
                </el-button>
              </div>
            </el-card>
          </template>
          <template v-if="detailTab==='model'">
            <el-card shadow="never" class="catalog-panel model-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{t('businessObject.objectFactFields')}} <el-tag type="info">{{modelFields.length}}</el-tag></h2>
                <el-input v-if="selected.fields.length" v-model="fieldFilter" class="entry-search" clearable
                  :placeholder="guide('modelSearch')" :aria-label="guide('modelSearch')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <el-empty v-if="!selected.fields.length" :description="t('businessObject.noObjectFields')" :image-size="48"/>
              <VxeTable v-else :data="modelFields" :min-height="0" border="inner" :column-config="{resizable:true}">
                <VxeColumn :title="guide('modelFieldName')" min-width="150">
                  <template #default="{row}"><strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.accessFieldKey')" min-width="180">
                  <template #default="{row}"><code>{{row.key}}</code></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.fieldType')" min-width="125">
                  <template #default="{row}"><el-tag size="small">{{row.type}}</el-tag></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.unit')" min-width="90">
                  <template #default="{row}">{{row.unit || '—'}}</template>
                </VxeColumn>
                <template #empty>
                  <el-empty :description="guide('noMatchingFields')" :image-size="48"/>
                </template>
              </VxeTable>
            </el-card>
          </template>
          <template v-if="!platform && ['relations','checks'].includes(detailTab) && actionEditor?.impact.length">
            <strong>{{t('businessObject.impact.title')}}</strong>
            <el-alert type="info" :closable="false" :title="t('businessObject.impact.hint')"/>
            <VxeTable :data="actionEditor.impact" border="inner" size="small">
              <VxeColumn v-for="key in ['trigger','revision','slot','stage','target','targetVersion','currentVersion']"
                :key="key" :field="key" :title="t('businessObject.impact.'+key)" min-width="125"/>
              <VxeColumn :title="t('businessObject.state')" min-width="160"><template #default="{row}">
                <el-tag :type="row.status==='compatible'?'info':'warning'">{{t('businessObject.impact.'+row.status)}}</el-tag>
              </template></VxeColumn>
              <VxeColumn :title="t('businessObject.impact.latest')" min-width="170"><template #default="{row}">
                <span>{{row.latest?.resultCode??'—'}}</span>
                <el-button v-if="row.latest?.traceId" v-operation="'BusinessObject.traceOperations'" link type="primary"
                  @click="inspectImpact(row.latest.traceId)">{{t('businessObject.parallel.trace')}}</el-button>
              </template></VxeColumn>
            </VxeTable>
          </template>
          <template v-if="detailTab==='relations'">
            <el-card shadow="never" class="catalog-panel relation-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{relationText('links')}} <el-tag type="info">{{relationRows.length}}</el-tag></h2>
                <el-input v-if="objectRelations.length" v-model="relationQuery" class="entry-search" clearable
                  :placeholder="relationText('searchLinks')" :aria-label="relationText('searchLinks')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <el-empty v-if="!objectRelations.length" :description="relationText('emptyLinks')" :image-size="48"/>
              <VxeTable v-else :data="relationRows" border="inner" :column-config="{resizable:true}" :min-height="0">
                <VxeColumn :title="relationText('edge')" min-width="225">
                  <template #default="{row}">
                    <div v-for="side in ['source','target']" :key="side" class="relation-end">
                      <el-tag size="small" :type="row[side]===selected.objectType?'primary':'info'">{{relationText(side)}}</el-tag>
                      <div>
                        <strong>{{row[side+'Name'] || row[side]}}</strong>
                        <el-tag type="info" size="small">v{{row[side+'Version']}}</el-tag>
                        <div v-if="row[side+'Name']" class="entry-code">{{row[side]}}</div>
                      </div>
                    </div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="relationText('kind')" min-width="150">
                  <template #default="{row}">
                    <el-tag size="small">{{relationText(row.definition.kind)}}</el-tag>
                    <div>{{relationText(row.definition.cardinality)}} · {{relationText(row.definition.required?'required':'optional')}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="relationText('operation')" min-width="180">
                  <template #default="{row}">
                    <code>{{row.authorizedOperation || '—'}}</code>
                    <div class="relation-note">{{relationText('owner')}} · {{row.writeOwner || '—'}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="relationText('key')" min-width="155">
                  <template #default="{row}">
                    <code>{{row.definition.keySource || '—'}}</code>
                    <div class="relation-note">{{relationText('withdrawal')}} · {{relationText(row.definition.withdrawal)}}</div>
                  </template>
                </VxeColumn>
              </VxeTable>
            </el-card>
            <el-card shadow="never" class="catalog-panel relation-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{relationText('resources')}} <el-tag type="info">{{resourceRows.length}}</el-tag></h2>
                <el-input v-if="scopeResources.length" v-model="resourceQuery" class="entry-search" clearable
                  :placeholder="relationText('searchResources')" :aria-label="relationText('searchResources')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <el-empty v-if="!scopeResources.length" :description="relationText('emptyResources')" :image-size="48"/>
              <VxeTable v-else :data="resourceRows" border="inner" :column-config="{resizable:true}" :min-height="0">
                <VxeColumn :title="t('authorizationCenter.fieldResource')" min-width="135">
                  <template #default="{row}"><strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.resource')" min-width="180">
                  <template #default="{row}"><code>{{row.resource}}</code></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.scope')" min-width="120">
                  <template #default="{row}">
                    <el-tag v-if="row.scope" size="small">{{relationText(row.scope)}}</el-tag>
                    <span v-else>—</span>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.parentResource')" min-width="165">
                  <template #default="{row}">
                    <div v-if="row.parent">{{locale.startsWith('zh') ? row.parent.nameZh : row.parent.nameEn}}</div>
                    <code>{{row.parentResource || '—'}}</code>
                  </template>
                </VxeColumn>
              </VxeTable>
            </el-card>
          </template>
          <template v-if="detailTab==='operations'">
            <el-card shadow="never" class="catalog-panel contract-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{t('businessObject.interactions')}} <el-tag type="info">{{contractRows.length}}</el-tag></h2>
                <el-input v-model="contractQuery" class="entry-search" clearable
                  :aria-label="guide('contractSearch')" :placeholder="guide('contractSearch')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <VxeTable :data="contractRows" border="inner" :min-height="0" :column-config="{resizable:true}">
                <VxeColumn type="expand" width="42">
                  <template #content="{row}">
                    <div class="contract-capabilities">
                      <p v-if="!row.interaction.capabilities.length" class="object-empty-note">{{guide('noContractCapabilities')}}</p>
                      <el-descriptions v-for="(capability,index) in row.interaction.capabilities" :key="index"
                        :title="t('businessObject.services.'+capability.service)" :column="1" size="small" border>
                        <el-descriptions-item :label="t('businessObject.completion')">{{t('businessObject.completions.'+capability.completion)}}</el-descriptions-item>
                        <el-descriptions-item :label="t('businessObject.reference')"><code>{{capability.reference || '—'}}</code></el-descriptions-item>
                        <el-descriptions-item :label="t('businessObject.purpose')">{{capability.purpose || '—'}}</el-descriptions-item>
                        <el-descriptions-item :label="t('workflow.tabs.contracts')">
                          <code>{{capability.dataContract || '—'}}</code>
                          <el-tag v-if="capability.dataVersion != null" size="small" type="info">v{{capability.dataVersion}}</el-tag>
                        </el-descriptions-item>
                        <el-descriptions-item :label="t('businessObject.inputs')"><code>{{contractInputKeys(capability.fields)}}</code></el-descriptions-item>
                        <el-descriptions-item :label="t('businessObject.outcomes')"><code>{{capability.outcomes.join(', ') || '—'}}</code></el-descriptions-item>
                      </el-descriptions>
                    </div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.action')" min-width="145">
                  <template #default="{row}">
                    <strong>{{locale.startsWith('zh') ? row.nameZh : row.nameEn}}</strong>
                    <div class="entry-code">{{row.operationCode}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.interoperationCode')" min-width="175">
                  <template #default="{row}">
                    <code>{{row.interaction.code}}</code>
                    <el-tag size="small" type="info" :title="t('businessObject.contractVersion')">v{{row.interaction.version}}</el-tag>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.trigger')" min-width="110">
                  <template #default="{row}"><el-tag size="small">{{t('businessObject.triggers.'+row.interaction.trigger)}}</el-tag></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.permission')" min-width="184">
                  <template #default="{row}"><code>{{row.permissionCode || '—'}}</code></template>
                </VxeColumn>
              </VxeTable>
            </el-card>
          </template>
          <template v-if="detailTab==='lifecycle'">
            <el-card shadow="never" class="catalog-panel lifecycle-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">
                  {{guide('lifecycleOutcomes')}}
                  <el-tag type="info">{{lifecycleRows.length}}</el-tag>
                  <InfoHint :content="t('businessObject.studio.lifecycleHint')"/>
                </h2>
                <el-input v-if="transitions.length" v-model="lifecycleQuery" class="entry-search" clearable
                  :placeholder="guide('lifecycleSearch')" :aria-label="guide('lifecycleSearch')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <el-empty v-if="!transitions.length" :description="guide('noOutcomes')" :image-size="48"/>
              <VxeTable v-else :data="lifecycleRows" :min-height="0" border="inner" :column-config="{resizable:true}">
                <VxeColumn :title="t('businessObject.studio.operation')" min-width="198">
                  <template #default="{row}">
                    <strong v-if="row.label">{{row.label}}</strong>
                    <div class="entry-code">{{row.operation}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.reference')" min-width="196">
                  <template #default="{row}"><code>{{row.reference || '—'}}</code></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.result')" min-width="120">
                  <template #default="{row}"><el-tag size="small" type="info">{{row.result}}</el-tag></template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.studio.state')" min-width="118">
                  <template #default="{row}">
                    <el-tag v-if="row.state && row.state !== '—'" size="small">{{row.state}}</el-tag>
                    <el-text v-else type="info">{{guide('stateMissing')}}</el-text>
                  </template>
                </VxeColumn>
                <template #empty>
                  <el-empty :description="guide('noMatchingOutcomes')" :image-size="48"/>
                </template>
              </VxeTable>
            </el-card>
          </template>

          <template v-if="detailTab==='dataAccess'">
            <div class="object-contract-sections">
              <el-card shadow="never" class="catalog-panel access-panel">
                <header><h2 class="detail-section-title">{{t('businessObject.accessBasis')}}</h2></header>
                <VxeTable v-if="scopeResources.length" size="small" :min-height="0" :data="scopeResources" :column-config="{resizable:true}" border="inner">
                  <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('authorizationCenter.fieldResource')" min-width="140"/>
                  <VxeColumn field="resource" :title="platform ? guide('resourceCode') : t('businessObject.code')" min-width="190">
                    <template #default="{row}"><code>{{row.resource}}</code></template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.accessOwnership')" min-width="135"><template #default="{row}">{{row.ownership?(locale.startsWith('zh')?row.ownership.nameZh:row.ownership.nameEn):'—'}}</template></VxeColumn>
                  <VxeColumn :title="t('businessObject.accessParent')" min-width="135"><template #default="{row}">{{row.parent?(locale.startsWith('zh')?row.parent.nameZh:row.parent.nameEn):'—'}}</template></VxeColumn>
                </VxeTable>
                <p v-else class="object-empty-note">{{t('businessObject.noAccessDeclaration')}}</p>
              </el-card>
              <el-card shadow="never" class="catalog-panel access-panel">
                <header><h2 class="detail-section-title">{{t('businessObject.accessOperationScopes')}}<InfoHint :content="t('businessObject.accessConnectionHint')"/></h2></header>
                <VxeTable v-if="accessOperations.length" size="small" :min-height="0" :data="accessOperations" :column-config="{resizable:true}" border="inner">
                  <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.action')" min-width="145"/>
                  <VxeColumn field="permissionCode" :title="t('businessObject.permission')" min-width="218">
                    <template #default="{row}"><code>{{row.permissionCode || '—'}}</code></template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.accessOperationScopes')" min-width="132"><template #default="{row}">{{row.scopes.map((scope: string)=>t('authorizationCenter.scopes.'+scope)).join('、')}}</template></VxeColumn>
                  <VxeColumn :title="t('businessObject.accessConnection')" min-width="134"><template #default="{row}"><el-tag class="app-status-tag" :type="row.guarded?'success':platform?'primary':'info'">{{t(row.guarded?'businessObject.accessGuarded':'businessObject.accessDeclared')}}</el-tag></template></VxeColumn>
                </VxeTable>
                <p v-else class="object-empty-note">{{t('businessObject.noAccessOperations')}}</p>
                <header v-if="conditionFields.length"><h2 class="detail-section-title">{{t('businessObject.accessConditionFields')}}</h2></header>
                <VxeTable v-if="conditionFields.length" size="small" :min-height="0" :data="conditionFields" :column-config="{resizable:true}" border="inner">
                  <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.name')" min-width="140" />
                  <VxeColumn field="field" :title="t('businessObject.accessFieldKey')" min-width="150" />
                  <VxeColumn :title="t('businessObject.action')" min-width="160"><template #default="{row}">{{row.applicableOperations.map((operation: Descriptor['operations'][number])=>locale.startsWith('zh')?operation.nameZh:operation.nameEn).join('、')||'—'}}</template></VxeColumn>
                  <VxeColumn :title="t('businessObject.conditionOperators')" min-width="150"><template #default="{row}">{{row.operators.map((operator: string)=>t('authorizationCenter.rules.operators.'+operator)).join('、')}}</template></VxeColumn>
                  <VxeColumn :title="t('authorizationCenter.rules.parameter')" min-width="160"><template #default="{row}">{{row.parameters?.map((parameter: string)=>t('authorizationCenter.rules.parameters.'+parameter)).join('、')||'—'}}</template></VxeColumn>
                  <VxeColumn :title="t('businessObject.conditionSource')" min-width="200"><template #default="{row}">{{t('businessObject.conditionSources.'+(row.source||'TEXT'))}}{{row.dictionary?' · '+row.dictionary:''}}</template></VxeColumn>
                </VxeTable>
                <p v-else class="object-empty-note">{{guide('noScopeFields')}}</p>
              </el-card>
              <el-card shadow="never" class="catalog-panel access-panel">
                <header><h2 class="detail-section-title">{{t('businessObject.accessProtectedFields')}}</h2></header>
                <VxeTable v-if="protectedFields.length" size="small" :min-height="0" :data="protectedFields" :column-config="{resizable:true}" border="inner">
                  <VxeColumn v-if="!platform || scopeResources.length > 1" :field="locale.startsWith('zh')?'resourceNameZh':'resourceNameEn'" :title="t('authorizationCenter.fieldResource')" min-width="160" />
                  <VxeColumn :field="locale.startsWith('zh')?'nameZh':'nameEn'" :title="t('businessObject.name')" min-width="150" />
                  <VxeColumn field="field" :title="t('businessObject.accessFieldKey')" min-width="180">
                    <template #default="{row}"><code>{{row.field}}</code></template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.protectionModes')" min-width="240">
                    <template #default="{row}">
                      <div class="protection-modes">
                        <el-tag v-for="mode in row.modes" :key="mode" type="info" size="small">{{t('authorizationCenter.fieldModes.'+mode)}}</el-tag>
                        <span v-if="!row.modes.length">—</span>
                      </div>
                    </template>
                  </VxeColumn>
                </VxeTable>
                <p v-else class="object-empty-note">{{t('businessObject.noProtectedFields')}}</p>
              </el-card>
            </div>
          </template>
          <template v-if="detailTab==='capabilities'">
            <el-card shadow="never" class="catalog-panel capability-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">
                  {{t('businessObject.codingDeclaration')}}
                  <el-tag type="info">{{selected.codingFields?.length ?? 0}}</el-tag>
                  <InfoHint :content="t('businessObject.codingDeclarationHint')"/>
                </h2>
              </div>
              <VxeTable v-if="selected.codingFields?.length" :data="selected.codingFields" :min-height="0" :column-config="{resizable:true}" border="inner">
                <VxeColumn :title="t('coding.field')" min-width="165">
                  <template #default="{row}">
                    <strong v-if="codingFieldLabels.get(row.field)">{{codingFieldLabels.get(row.field)}}</strong>
                    <div class="entry-code">{{row.field}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.action')" min-width="220">
                  <template #default="{row}">
                    <strong v-if="capabilityOperations.get(row.operationCode)?.label">{{capabilityOperations.get(row.operationCode)?.label}}</strong>
                    <div class="entry-code">{{capabilityOperations.get(row.operationCode)?.id || selected.objectType+'.'+row.operationCode}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn field="maxLength" :title="t('businessObject.codingMaxLength')" min-width="145" align="right"/>
              </VxeTable>
              <el-empty v-else :description="t('businessObject.noCodingDeclaration')" :image-size="48"/>
            </el-card>
            <el-card shadow="never" class="catalog-panel capability-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">
                  {{t('businessObject.capabilityOverview')}}
                  <el-tag type="info">{{visibleCapabilities.length}}</el-tag>
                  <InfoHint :content="t('businessObject.capabilityOverviewHint')"/>
                </h2>
                <el-input v-if="capabilityRows.length" v-model="capabilityQuery" class="entry-search" clearable
                  :placeholder="guide('capabilitySearch')" :aria-label="guide('capabilitySearch')">
                  <template #prefix><AppIcon name="search" :size="18"/></template>
                </el-input>
              </div>
              <el-empty v-if="!capabilityRows.length" :description="t('businessObject.noConfigurableCapabilities')" :image-size="48"/>
              <VxeTable v-else :data="visibleCapabilities" :min-height="0" border="inner" :column-config="{resizable:true}">
                <VxeColumn :title="t('businessObject.action')" min-width="190">
                  <template #default="{row}">
                    <strong v-if="row.operationName">{{row.operationName}}</strong>
                    <div class="entry-code">{{row.operation}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.service')" min-width="110">
                  <template #default="{row}">
                    <el-tag size="small">{{row.serviceName}}</el-tag>
                    <div class="entry-code">{{row.service}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.contractReference')" min-width="172">
                  <template #default="{row}">
                    <code>{{row.contract}}</code>
                    <el-tag type="info" size="small" :title="t('businessObject.contractVersion')">v{{row.version}}</el-tag>
                  </template>
                </VxeColumn>
                <VxeColumn :title="t('businessObject.directoryConsumers')" min-width="182">
                  <template #default="{row}">
                    <div v-for="consumer in row.consumers" :key="consumer" class="entry-code">{{consumer}}</div>
                  </template>
                </VxeColumn>
                <VxeColumn v-if="!platform" :title="t('businessObject.directoryInstances')" min-width="225">
                  <template #default="{row}">
                    <div v-for="item in row.instances" :key="item.id">
                      {{item.reference}}
                      <el-tag v-if="item.available===false" type="warning">{{t('businessObject.directoryMissing')}}</el-tag>
                      <el-tag v-if="item.available===true" type="info">{{t('businessObject.registry.matched')}}</el-tag>
                      <el-tag v-if="row.service==='PRINT'" :type="item.online===false?'warning':'info'">
                        {{t('businessObject.registry.renderer')}} · {{readinessText(item.online)}}
                      </el-tag>
                      <el-tag v-if="item.enabled===false" type="info">{{t('businessObject.directoryDisabled')}}</el-tag>
                    </div>
                    <span v-if="!row.instances.length">—</span>
                  </template>
                </VxeColumn>
                <VxeColumn v-if="!platform && capabilityRows.some(item => item.service==='WORKFLOW' || item.service==='PRINT')" :title="t('businessObject.operations')" min-width="150">
                  <template #default="{row}">
                    <el-button v-if="['WORKFLOW','PRINT'].includes(row.service)" link type="primary" @click="navigate(onlyWorkflow?'workflow':'binding')">{{t('businessObject.configureCapability')}}</el-button>
                    <span v-else>—</span>
                  </template>
                </VxeColumn>
                <template #empty><el-empty :description="guide('noMatchingCapabilities')" :image-size="48"/></template>
              </VxeTable>
            </el-card>
          </template>
          <KeepAlive v-if="!platform && selected.codingFields?.length">
       <CodingConfiguration @loaded="acceptEncoders" v-if="detailTab==='capabilities'" :key="selected.objectType" :descriptor="selected" :api="api" :error-text="errorText" />
          </KeepAlive>
          <template v-if="detailTab==='pages'">
            <VxeTable v-if="!platform" :data="entries" border="inner" size="small">
              <VxeColumn v-for="key in ['operationId','pagePath','method','apiPath']" :key="key" :field="key" :title="t('businessObject.studio.'+key)" min-width="140"/>
            </VxeTable>
            <template v-else>
              <el-card shadow="never" class="catalog-panel">
                <div class="detail-section-heading catalog-heading">
                  <h2 class="detail-section-title">{{t('businessObject.pageRelations')}} <el-tag type="info">{{entryRows.length}}</el-tag></h2>
                  <el-input v-model="entryQuery" class="entry-search" clearable :aria-label="guide('entrySearch')" :placeholder="guide('entrySearch')" @input="entryPage=1">
                    <template #prefix><AppIcon name="search" :size="18"/></template>
                  </el-input>
                </div>
                <VxeTable :data="entryRows.slice((entryPage-1)*10,entryPage*10)" :min-height="0" :column-config="{resizable:true}" border="inner">
                  <VxeColumn :title="t('businessObject.pageOperation')" min-width="190">
                    <template #default="{row}">
                      <strong>{{locale.startsWith('zh') ? row.pageOperation.nameZh : row.pageOperation.nameEn}}</strong>
                      <div class="entry-code">{{row.operationId}}</div>
                    </template>
                  </VxeColumn>
                  <VxeColumn :title="guide('entryEndpoint')" min-width="285" width="40%">
                    <template #default="{row}">
                      <div class="entry-path">{{row.pageOperation.pagePath || '—'}}</div>
                      <div class="entry-api">
                        <el-tag size="small">{{row.pageOperation.method}}</el-tag>
                        <code>{{row.pageOperation.apiPath}}</code>
                      </div>
                    </template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.state')" min-width="100">
                    <template #default="{row}">
                      <el-tag class="app-status-tag" :type="entryEnabled(row.operationId) ? 'success' : row.controllable ? 'warning' : 'info'">
                        {{entryEnabled(row.operationId) ? t('businessObject.enabled') : row.controllable ? t('businessObject.disabled') : guide('declaredOnly')}}
                      </el-tag>
                    </template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.operations')" min-width="170">
                    <template #default="{row}">
                      <el-button link type="primary" @click="entryDetail=row">{{guide('entryDetails')}}</el-button>
                      <el-button v-if="row.controllable" v-operation="'BusinessObject.control'" link :type="entryEnabled(row.operationId)?'danger':'primary'" :disabled="busy" @click="controlEntry(row.operationId)">
                        {{t(entryEnabled(row.operationId)?'businessObject.disableEntry':'businessObject.enableEntry')}}
                      </el-button>
                    </template>
                  </VxeColumn>
                </VxeTable>
                <AppPagination v-if="entryRows.length>10" v-model:current-page="entryPage" :page-size="10" :total="entryRows.length" layout="prev, pager, next"/>
              </el-card>
              <ManagedDialog :model-value="!!entryDetail" :title="guide('entryTitle')" @update:model-value="visible => { if (!visible) entryDetail=undefined }">
                <template v-if="entryDetail">
                  <el-descriptions :column="1" class="catalog-readonly entry-detail">
                    <el-descriptions-item :label="t('businessObject.pageOperation')">{{locale.startsWith('zh') ? entryDetail.pageOperation.nameZh : entryDetail.pageOperation.nameEn}}</el-descriptions-item>
                    <el-descriptions-item :label="t('businessObject.studio.operationId')">{{entryDetail.operationId}}</el-descriptions-item>
                    <el-descriptions-item :label="t('businessObject.action')">{{entryDetail.compatibleOperationCode}}</el-descriptions-item>
                    <el-descriptions-item :label="t('businessObject.studio.pagePath')">{{entryDetail.pageOperation.pagePath || '—'}}</el-descriptions-item>
                    <el-descriptions-item :label="t('businessObject.businessEndpoint')">{{entryDetail.pageOperation.method}} {{entryDetail.pageOperation.apiPath}}</el-descriptions-item>
                    <el-descriptions-item :label="t('businessObject.permission')">{{entryDetail.permissionCode || '—'}}</el-descriptions-item>
                  </el-descriptions>
                  <el-alert type="info" show-icon :closable="false" :title="t('businessObject.pageRelationHint')"/>
                </template>
              </ManagedDialog>
            </template>
          </template>
          <template v-if="detailTab==='checks'">
            <template v-if="!platform">
              <el-card shadow="never" class="catalog-panel check-panel">
                <div class="detail-section-heading catalog-heading">
                  <h2 class="detail-section-title">{{guide('readinessTitle')}} <el-tag class="app-status-tag" type="info">{{checkLabel}}</el-tag>
                    <el-tag v-if="checkSummary.excluded" class="app-status-tag" type="info">{{t('businessObject.configSummary.excluded',{count:checkSummary.excluded})}}</el-tag></h2>
                  <el-button v-operation="'BusinessObject.readiness'" type="primary" :loading="busy" @click="inspectReadiness">
                    <AppIcon name="refresh" :size="16"/>{{t('businessObject.checkReadiness')}}
                  </el-button>
                </div>
                <el-alert v-if="selectedCatalogRow?.enabled===false" :title="t('businessObject.inactiveHint')" type="warning" :closable="false"/>
                <VxeTable v-if="checks.length" :min-height="0" :column-config="{resizable:true}" :data="readinessRows" border="inner">
                  <VxeColumn field="name" :title="t('businessObject.businessOperation')" min-width="180"/>
                  <VxeColumn v-for="column in [{key:'enabled',label:'platformEnabled'},{key:'connected',label:'pageConnected'},{key:'published',label:'executionPublished'}]" :key="column.key" :title="t('businessObject.'+column.label)" min-width="140">
                    <template #default="{row}">
                      <el-tag class="app-status-tag" :type="checkTone(row[column.key])">{{statusText(row[column.key])}}</el-tag>
                    </template>
                  </VxeColumn>
                </VxeTable>
                <el-empty v-else :description="guide('noReadiness')" :image-size="48"/>
              </el-card>
              <el-card v-if="dependencyChecks.length" shadow="never" class="catalog-panel check-panel">
                <div class="detail-section-heading catalog-heading">
                  <h2 class="detail-section-title">{{t('businessObject.dependencyChecks')}} <el-tag type="info">{{dependencyChecks.length}}</el-tag></h2>
                </div>
                <VxeTable :min-height="0" :data="dependencyChecks" :column-config="{resizable:true}" border="inner">
                  <VxeColumn field="operationCode" :title="t('businessObject.action')" min-width="130"/>
                  <VxeColumn :title="t('businessObject.checkItem')" min-width="160">
                    <template #default="{row}">{{t('businessObject.checks.'+row.code)}}</template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.state')" min-width="150">
                    <template #default="{row}">
                      <el-tag class="app-status-tag" :type="checkTone(checkStatus(row))">{{statusText(checkStatus(row))}}</el-tag>
                      <div v-if="row.category==='LIVE'" class="relation-note">{{t('businessObject.liveHint')}}</div>
                    </template>
                  </VxeColumn>
                  <VxeColumn field="target" :title="t('businessObject.checkTarget')" min-width="160"/>
                </VxeTable>
              </el-card>
            </template>
            <el-card shadow="never" class="catalog-panel check-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{guide('proposalTitle')}} <el-tag type="info">{{guide('reviewOnly')}}</el-tag></h2>
              </div>
              <el-alert :closable="false" show-icon type="info" :title="t('businessObject.studio.proposal')"/>
              <el-form label-position="top" class="proposal-fields" @submit.prevent>
                <el-form-item :label="t('businessObject.studio.extension')">
                  <el-input v-model="extension" maxlength="64" show-word-limit clearable :placeholder="guide('extensionPlaceholder')"/>
                </el-form-item>
                <el-form-item v-if="transitions.length" :label="t('businessObject.studio.target')">
                  <el-select v-model="targetType" clearable filterable @change="clearTarget">
                    <el-option v-for="row in rows.filter(r=>r.descriptor.objectType!==selected?.objectType)" :key="row.descriptor.objectType" :label="name(row.descriptor)" :value="row.descriptor.objectType"/>
                  </el-select>
                </el-form-item>
                <template v-if="transitions.length && target">
                    <el-form-item :label="t('businessObject.outcomes')">
                      <el-select v-model="outcome" clearable>
                        <el-option v-for="row in transitions" :key="JSON.stringify(row)" :value="JSON.stringify(row)" :label="[row.operation,row.reference,row.result].join(' · ')" />
                      </el-select>
                    </el-form-item>
                    <el-form-item :label="guide('targetAction')">
                      <el-select v-model="targetOperation" clearable filterable>
                        <el-option v-for="op in target.operations" :key="op.operationId" :value="op.operationId" :label="op.operationId"/>
                      </el-select>
                    </el-form-item>
                    <el-form-item v-for="side in ['source','destination']" :key="side" :label="t('businessObject.studio.'+side)">
                      <el-select :model-value="side==='source'?sourceField:targetField" clearable filterable @update:model-value="side==='source'?sourceField=$event:targetField=$event">
                        <el-option v-for="f in (side==='source'?selected:target).fields" :key="f.key" :value="f.key" :label="f.key+' · '+f.type" />
                      </el-select>
                    </el-form-item>
                </template>
              </el-form>
              <el-alert v-for="issue in issues" :key="issue" :title="t('businessObject.studio.'+issue)" type="warning" show-icon :closable="false"/>
            </el-card>
            <el-card shadow="never" class="catalog-panel check-panel">
              <div class="detail-section-heading catalog-heading">
                <h2 class="detail-section-title">{{guide('proposalPreview')}} <el-tag type="info" size="small">JSON</el-tag></h2>
                <el-button type="primary" plain @click="copyProposal">{{guide('copyProposal')}}</el-button>
              </div>
              <el-input class="proposal-json" type="textarea" readonly :autosize="{minRows:5,maxRows:16}"
                :aria-label="guide('proposalPreview')" :model-value="proposalText"/>
            </el-card>
          </template>
          <template v-if="detailTab==='governance'">
            <template v-if="platform">
              <el-card shadow="never" class="catalog-panel">
                <div class="detail-section-heading catalog-heading">
                  <h2 class="detail-section-title">{{guide('count_governance')}} <el-tag type="info">{{activeGrants.length}}</el-tag></h2>
                  <el-button v-operation="'BusinessObject.grant'" type="primary" :disabled="busy" @click="tenant='';grantDialog=true">
                    <AppIcon name="add" :size="18"/>{{guide('grantTenant')}}
                  </el-button>
                </div>
                <el-alert type="info" show-icon :closable="false" :title="guide('grantHint')"/>
                <VxeTable :data="activeGrants" :min-height="0" border="inner" :column-config="{resizable:true}">
                  <VxeColumn :title="t('businessObject.tenant')" min-width="160" width="54%">
                    <template #default="{row}">{{tenants.find(v=>v.id===row.tenant_id)?.name || row.tenant_id}}</template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.state')" min-width="90">
                    <template #default><el-tag class="app-status-tag" type="success">{{t('businessObject.enabled')}}</el-tag></template>
                  </VxeColumn>
                  <VxeColumn :title="t('businessObject.operations')" min-width="120">
                    <template #default="{row}">
                      <el-button v-operation="'BusinessObject.grant'" link type="danger" :disabled="busy" @click="grant(row.tenant_id,false)">{{t('businessObject.revoke')}}</el-button>
                    </template>
                  </VxeColumn>
                </VxeTable>
              </el-card>
              <ManagedDialog v-model="grantDialog" :title="guide('grantTenant')" width="min(480px, calc(100vw - 32px))" :busy="busy" :close-on-click-modal="false" :close-on-press-escape="!busy">
                <el-form v-if="grantCandidates.length" label-position="top" class="business-border-label-form catalog-grant-dialog" @submit.prevent>
                  <el-form-item :label="t('businessObject.tenant')" required>
                    <el-select v-model="tenant" filterable :disabled="busy">
                      <el-option v-for="item in grantCandidates" :key="item.id" :label="item.name" :value="item.id"/>
                    </el-select>
                  </el-form-item>
                </el-form>
                <el-empty v-else :description="guide('noGrantCandidates')" :image-size="64"/>
                <template #footer>
                  <el-button :disabled="busy" @click="grantDialog=false">{{guide('cancelGrant')}}</el-button>
                  <el-button v-if="grantCandidates.length" v-operation="'BusinessObject.grant'" type="primary" :disabled="!tenant" :loading="busy" @click="grant(tenant,true)">{{t('businessObject.authorize')}}</el-button>
                </template>
              </ManagedDialog>
            </template>
            <template v-else>
              <el-descriptions :column="1" border>
                <el-descriptions-item :label="t('businessObject.contractVersion')">{{selected.version}}</el-descriptions-item>
                <el-descriptions-item :label="t('businessObject.studio.revision')">{{revision}}</el-descriptions-item>
                <el-descriptions-item :label="t('businessObject.publishedVersion')">{{published}}</el-descriptions-item>
              </el-descriptions>
              <VxeTable :data="bindings" size="small" border="inner">
                <VxeColumn field="name" :title="t('businessObject.bindingName')" />
                <VxeColumn field="operationId" :title="t('businessObject.action')" />
                <VxeColumn field="service" :title="t('businessObject.service')" />
                <VxeColumn field="definitionVersion" :title="t('businessObject.contractVersion')" />
              </VxeTable>
              <el-alert :title="t('businessObject.studio.publishHint')" type="info" :closable="false"/>
            </template>
          </template>
          <!-- 只隐藏绑定表单，切换工作区时保留表单引用及校验状态。 -->
          <div v-if="!platform && pageOperations(selected).length" v-show="detailTab==='configuration'&&isBinding" class="object-contract-sections">
            <div class="object-config-toolbar">
              <el-tag type="info">{{t('businessObject.publishedVersion')}} · {{published}}</el-tag>
              <el-button v-operation="'BusinessObject.save'" :disabled="!bindings.length" :loading="busy" @click="save()">{{guide('saveDraft')}}</el-button>
              <el-button v-operation="'BusinessObject.publish'" type="primary" :disabled="!bindings.length" :loading="busy" @click="save(true)">{{guide('publishBinding')}}</el-button>
            </div>
        <div class="object-config-toolbar"><el-button :disabled="busy" @click="add">{{t('businessObject.addBinding')}}</el-button><el-button :disabled="busy" @click="open(selected)">{{t('businessObject.reload')}}</el-button></div>
        <p v-if="!bindings.length" class="object-empty-note">{{t('businessObject.noBusinessBindings')}}</p>
        <p v-if="bindings.some(b=>b.operationCode&&b.service==='WORKFLOW'&&!(workflows[b.operationCode]?.length))" class="object-empty-note">{{t('businessObject.noWorkflow')}}</p>
        <el-form v-for="(b,index) in bindings" :key="b.id" :ref="form=>bindForm(b.id,form)" :model="b" :rules="bindingRules" label-position="top" class="business-border-label-form business-object-binding" :class="{'simple-workflow':onlyWorkflow&&bindable.length===1}" :disabled="busy">
          <el-form-item :label="t('businessObject.bindingName')" prop="name"><el-input v-model="b.name" maxlength="100"/></el-form-item>
          <el-form-item v-if="bindable.length!==1||!hasPageOperation(b,selected)" :label="t('businessObject.action')" prop="operationId">
            <el-select :model-value="b.operationId" :placeholder="t('businessObject.selectPageOperation')" filterable @update:model-value="selectPageOperation(b,selected,$event)">
              <el-option v-for="a in pageOperations(selected)" :key="a.operationId" :value="a.operationId" :label="locale.startsWith('zh')?a.nameZh:a.nameEn" />
            </el-select>
            <el-alert v-if="!pageOperations(selected).length" :title="t('businessObject.noPageOperation')" type="warning" :closable="false" />
          </el-form-item>

          <el-form-item v-if="!onlyWorkflow" :label="t('businessObject.service')"><template #label>{{t('businessObject.service')}}<InfoHint v-if="b.service!=='WORKFLOW'&&b.service!=='PRINT'" :content="t('businessObject.directHint')" /></template><el-select v-model="b.service" @change="changeService(b)"><el-option v-for="mode in selected.operations.find(a=>a.operationCode===b.operationCode)?.interaction.capabilities.map(c=>c.service)||[]" :key="mode" :value="mode" :label="t('businessObject.services.'+mode)"/></el-select></el-form-item>
          <el-form-item v-if="b.service==='WORKFLOW'" :label="t('businessObject.workflow')" prop="definitionId"><el-select :model-value="b.definitionId?`${b.definitionId}:${b.definitionVersion}`:undefined" @visible-change="visible=>{if(visible)refreshWorkflowOptions(b.operationCode)}" @update:model-value="workflowSelect(b,$event)"><el-option v-for="w in workflows[b.operationCode]||[]" :key="`${w.id}:${w.version}`" :value="`${w.id}:${w.version}`" :label="workflowLabel(b.operationCode,w)"/></el-select></el-form-item>
          <el-form-item v-else-if="b.service==='PRINT'" :label="t('businessObject.printScene')" required><el-select v-model="b.sceneCode"><el-option v-for="scene in printScenes[b.operationCode]||[]" :key="scene.code" :value="scene.code" :label="scene.name+' · '+scene.code"/></el-select></el-form-item>

          <!-- 只读操作信息横向平铺，长接口在本列内换行，不撑开弹窗。 -->
          <el-collapse v-if="hasPageOperation(b,selected)" class="binding-entry"><el-collapse-item name="entry" :title="guide('technical')">
          <dl class="binding-operation-info">
           <div><dt>{{t('businessObject.action')}}</dt><dd>{{selected.objectType}}.{{b.operationCode}}</dd></div>
           <div><dt>{{t('businessObject.permission')}}</dt><dd>{{operationAction(selected,b.operationId)?.permissionCode}}</dd></div>
           <div v-if="b.definitionId"><dt>{{t('businessObject.workflow')}}</dt><dd>{{b.definitionId}} · v{{b.definitionVersion}}</dd></div>
           <div><dt>{{t('businessObject.businessEndpoint')}}</dt><dd>{{operationAction(selected,b.operationId)?.pageOperation?.method}} {{operationAction(selected,b.operationId)?.pageOperation?.apiPath}}</dd></div>
          </dl></el-collapse-item></el-collapse>

          <div v-for="(c,ci) in b.conditions" :key="ci" class="business-object-condition"><el-select v-model="c.field" :aria-label="t('businessObject.field')" @change="c.operator='EQ'"><el-option v-for="f in selected.fields" :key="f.key" :value="f.key" :label="locale.startsWith('zh')?f.nameZh:f.nameEn"/></el-select><el-select v-model="c.operator" :aria-label="t('businessObject.operator')"><el-option v-for="op in operators(c.field)" :key="op" :value="op" :label="t('businessObject.operators.'+op)"/></el-select><el-input v-model="c.value" :aria-label="t('businessObject.value')" maxlength="200"/><el-button @click="b.conditions.splice(ci,1)">{{t('businessObject.remove')}}</el-button></div>
          <div class="binding-actions">
          <el-button v-if="b.service==='WORKFLOW'&&b.operationCode" :disabled="busy" v-operation="'WorkflowDefinition.save'" @click="createWorkflow(b.operationCode)">{{t('businessObject.createWorkflow')}}</el-button>
          <el-button @click="b.conditions.push({field:'',operator:'EQ',value:''})">{{t('businessObject.addCondition')}}</el-button><el-button type="danger" plain @click="bindings.splice(index,1)">{{t('businessObject.removeBinding')}}</el-button>
          </div>
        </el-form>
          </div>
        </div>
      </div>
      <div v-if="!platform && (canvasOpen || previewOpen)" class="wizard-footer">
        <el-button @click="goStep(0)">{{tr('changeScene')}}</el-button>
        <el-button v-if="previewOpen" @click="goStep(1)">{{tr('back')}}</el-button>
        <el-button v-if="canvasOpen" type="primary" @click="goStep(2)">{{tr('nextSimulation')}}</el-button>
        <el-button v-if="previewOpen" type="primary" @click="goStep(3)">{{tr('nextCheck')}}</el-button>
      </div>
      </div>
    </template>
  </TabbedDetailTemplate>
  </div>
</template>
<style scoped>
.check-panel{min-width:0;container-type:inline-size}
.check-panel .proposal-fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:var(--app-section-gap)}
.proposal-fields .el-form-item{min-width:0;margin:0}
.proposal-json :deep(.el-textarea__inner){font-family:monospace;line-height:1.6;background:var(--el-fill-color-lighter);color:var(--el-text-color-primary)}
@container(max-width:560px){
  .check-panel .proposal-fields{grid-template-columns:minmax(0,1fr)}
}

.capability-panel,.model-panel,.lifecycle-panel,.relation-panel{min-width:0}
.capability-panel :deep(.el-empty),.model-panel :deep(.el-empty),.lifecycle-panel :deep(.el-empty){padding:var(--app-content-padding)}
.capability-panel code,.model-panel code,.lifecycle-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.model-panel .el-tag,.lifecycle-panel .el-tag{max-width:100%;height:auto;min-height:20px;white-space:normal;overflow-wrap:anywhere}
.relation-panel :deep(.el-empty){padding:var(--app-content-padding)}
.relation-panel code,.relation-note,.relation-end{white-space:normal;overflow-wrap:anywhere}
.relation-panel code{color:var(--el-text-color-regular)}
.relation-end{display:flex;align-items:flex-start;gap:8px}
.relation-end + .relation-end{margin-top:8px}
.relation-end strong + .el-tag{margin-inline-start:6px}
.relation-note{margin-top:4px;color:var(--el-text-color-regular);font-size:var(--el-font-size-small)}

.contract-panel{min-width:0}
.contract-panel code,.contract-capabilities :deep(.el-descriptions__content){white-space:normal;overflow-wrap:anywhere;color:var(--el-text-color-regular)}
.capability-panel code + .el-tag,.contract-panel code + .el-tag{margin-inline-start:6px}
.contract-capabilities{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,350px),1fr));gap:var(--app-section-gap);padding:var(--app-content-padding);background:var(--el-fill-color-lighter);align-items:start}
.contract-capabilities :deep(.el-descriptions){min-width:0}
.contract-capabilities :deep(.el-descriptions__table){table-layout:fixed}
.contract-capabilities :deep(.el-descriptions__label){width:110px;white-space:normal}
.contract-capabilities :deep(.el-descriptions__header){margin-bottom:var(--app-section-gap)}

.access-panel{min-width:0}
.access-panel code{color:var(--el-text-color-regular);white-space:normal;overflow-wrap:anywhere}
.access-panel .object-empty-note{margin:0;padding-block:var(--app-content-padding)}
.protection-modes{display:flex;align-items:center;flex-wrap:wrap;gap:4px}
.access-panel .app-status-tag,.protection-modes .el-tag{white-space:normal;height:auto;min-height:20px}

.catalog-object-code{max-width:100%;height:auto;min-height:var(--el-component-size-small);white-space:normal;overflow-wrap:anywhere}
.catalog-heading,.catalog-panel .detail-section-title{flex-wrap:wrap}
.catalog-heading .entry-search{width:min(100%,320px)}
.entry-code,.entry-path,.entry-api code,.catalog-readonly :deep(.el-descriptions__content){overflow-wrap:anywhere;white-space:normal}
.entry-code,.entry-api{margin-top:4px;font-size:var(--el-font-size-small)}
.entry-code{font-family:monospace;color:var(--el-text-color-regular)}
.entry-api{display:flex;align-items:baseline;gap:6px}
.entry-api code{min-width:0}
.catalog-readonly :deep(.el-descriptions__label){display:inline-block;min-width:9em}
.catalog-grant-dialog .el-form-item{margin-bottom:0}
.entry-detail{margin-bottom:var(--app-section-gap)}

.catalog-panel :deep(.el-card__body){display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap)}

.catalog-detail .journey-shell,.catalog-detail .object-studio{background:transparent}
.catalog-detail .object-studio{align-items:start}
.catalog-detail .studio-menu .el-button :deep(>span),.catalog-grid .el-button :deep(>span){gap:8px}
.catalog-detail .studio-menu [aria-current=page]{font-weight:600}
.catalog-symbol{display:inline-flex;align-items:center;color:var(--el-color-primary)}
.catalog-grid .task-row b{font-size:var(--el-font-size-base);font-weight:600;color:var(--el-text-color-primary)}
.catalog-detail .object-studio{grid-template-columns:clamp(164px,16%,220px) minmax(0,1fr);padding:0;gap:var(--app-section-gap)}
.catalog-detail .studio-menu{align-self:start;border:1px solid var(--el-border-color-lighter);border-radius:var(--app-card-radius);background:var(--el-bg-color);padding:var(--app-content-padding)}
.catalog-detail .studio-menu strong{padding:var(--app-content-padding);color:var(--el-text-color-secondary)}
.catalog-detail .studio-menu strong:not(:first-child){border-top:1px solid var(--el-border-color-lighter)}
.catalog-detail .studio-menu .el-button{min-height:36px}
.catalog-grid.scene-grid{grid-template-columns:repeat(2,minmax(0,1fr));gap:var(--app-section-gap)}
.catalog-grid.scene-grid .task-row{padding:var(--app-content-padding);gap:8px;background:var(--el-bg-color);border-radius:var(--app-card-radius);border-color:var(--el-border-color-lighter)}
.catalog-grid .task-row>div{flex-basis:150px}
.catalog-grid .task-row p{margin-top:var(--app-section-gap);font-size:var(--el-font-size-base);color:var(--el-text-color-regular)}
.catalog-stats :deep(.el-card__header){padding:var(--app-content-padding)}
.catalog-counts{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:var(--app-section-gap)}
.tenant-counts{grid-template-columns:repeat(3,minmax(0,1fr))}
.catalog-counts .el-button{height:auto;margin:0;padding:var(--app-content-padding);text-align:start;white-space:normal}
.catalog-counts .el-button :deep(>span){width:100%;justify-content:space-between}
.catalog-counts b{display:block;font-size:var(--el-font-size-extra-large);color:var(--el-color-primary);margin-bottom:4px}
@container(max-width:760px){
  .catalog-detail .object-studio{grid-template-columns:minmax(0,1fr)}
  .catalog-detail .studio-menu{flex-direction:row;flex-wrap:nowrap;overflow:auto;max-width:100%}
  .catalog-detail .studio-menu strong{display:none}
  .catalog-detail .studio-menu .el-button{flex:none;min-height:44px}
}

@container(max-width:900px){
  .catalog-grid.scene-grid{grid-template-columns:1fr}
  .catalog-counts:not(.tenant-counts){grid-template-columns:repeat(2,minmax(0,1fr))}
}
@container(max-width:520px){
  .catalog-counts,.catalog-counts:not(.tenant-counts){grid-template-columns:minmax(0,1fr)}
}
.journey-shell{container-type:inline-size;min-width:0;background:var(--el-bg-color);border-radius:var(--app-card-radius)}
.journey-top,.wizard-footer{display:flex;align-items:center;gap:var(--app-section-gap);padding:var(--app-content-padding);flex-wrap:wrap;border-bottom:1px solid var(--el-border-color-lighter)}
.journey-top{justify-content:space-between;gap:8px}
.journey-areas{order:-1}
.wizard-footer{gap:8px}
.catalog-counts .el-button :deep(>span){gap:8px;overflow-wrap:anywhere}
.catalog-grid .el-button{margin:0;white-space:normal;height:auto;min-height:var(--el-component-size)}
.wizard-footer{justify-content:flex-end;border-bottom:0;border-top:1px solid var(--el-border-color-lighter)}
.wizard-footer .el-button{margin:0}
.object-studio.standalone,.object-studio.canvas-wide{grid-template-columns:minmax(0,1fr)}
.object-studio.with-canvas:not(.canvas-wide){grid-template-columns:minmax(0,1.25fr) minmax(360px,1fr);align-items:start}
.scene-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,395px),1fr));gap:var(--app-section-gap)}
.scene-grid .task-row{border:1px solid var(--el-border-color-lighter);border-radius:var(--el-border-radius-base);min-height:90px}
.scene-grid .task-row b{display:flex;align-items:center;gap:var(--app-section-gap)}
.scene-grid .task-row b svg{color:var(--el-color-primary)}
.scene-grid .task-row p{margin-block-start:var(--app-section-gap)}
@container(max-width:900px){.object-studio.with-canvas:not(.canvas-wide){grid-template-columns:minmax(0,1fr)}}
@container(max-width:620px){.journey-areas{gap:var(--app-section-gap)}}

.task-row{display:flex;flex-wrap:wrap;align-items:center;gap:var(--app-section-gap);padding:var(--app-content-padding);border-block-end:1px solid var(--el-border-color-lighter)}
.task-row>div{flex:1 1 260px;min-width:0}
.task-row p,.task-hint{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small);overflow-wrap:anywhere}
.task-hint{padding:var(--app-content-padding);background:var(--el-fill-color-light)}
.binding-entry{grid-column:1/-1}
.business-object-binding.simple-workflow{grid-template-columns:repeat(auto-fit,minmax(min(100%,245px),1fr))}
.task-switch{gap:var(--app-section-gap)}

.object-studio{display:grid;grid-template-columns:minmax(150px,20%) minmax(0,1fr);gap:var(--app-section-gap);padding:var(--app-content-padding);background:var(--el-bg-color);border-radius:var(--app-card-radius)}
.studio-menu{display:flex;flex-direction:column;gap:var(--app-section-gap);border-inline-end:1px solid var(--el-border-color-lighter);padding-inline-end:var(--app-content-padding)}
.studio-menu .el-button{margin:0;justify-content:flex-start;height:auto;white-space:normal;text-align:start}
.studio-menu strong{color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
@media(max-width:760px){.object-studio{grid-template-columns:minmax(0,1fr)}.studio-menu{flex-direction:row;flex-wrap:wrap;border:0}.studio-menu strong{display:none}}
.object-filter-select { width: 150px; max-width: 100%; }
@media (max-width: 760px) {
  .object-filter-select { width: 100%; }
}
/* 展示分区继承公共Token，不覆盖公共卡片、描述列表及表格内部密度。 */
.object-contract-sections{container-type:inline-size;display:flex;flex-direction:column;gap:var(--app-section-gap);min-width:0}
.object-contract-section{flex:none;min-width:0;display:grid;grid-template-columns:minmax(0,1fr);gap:var(--app-section-gap);padding:var(--app-content-padding);border:1px solid var(--el-border-color-lighter);border-radius:var(--el-border-radius-base)}
.object-empty-note{margin:0;color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.object-contract-section h3{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin:0;font-size:var(--el-font-size-medium);font-weight:600}
.object-config-toolbar{display:flex;align-items:center;flex-wrap:wrap;gap:8px}
.object-config-toolbar .el-button{margin:0}

.business-object-binding{padding:var(--app-content-padding);border:1px solid var(--el-border-color-lighter);border-radius:var(--el-border-radius-base);display:grid;grid-template-columns:repeat(4,minmax(0,1fr));column-gap:16px;align-items:start}
.binding-operation-info,.business-object-binding>.business-object-condition,.binding-actions{grid-column:1/-1}
.binding-operation-info{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px;margin:0;padding:var(--app-content-padding);background:var(--el-fill-color-light);border-radius:var(--el-border-radius-base)}
.binding-operation-info dt{color:var(--el-text-color-secondary);font-size:var(--el-font-size-small)}
.binding-operation-info dd{margin:4px 0 0;color:var(--el-text-color-primary);overflow-wrap:anywhere}
@container (max-width:700px){.binding-operation-info{grid-template-columns:minmax(0,1fr);gap:8px}}
/* 操作独立成栏，避免按钮作为表单列被拉伸；只读接口信息在字段之后展示。 */
.binding-actions{display:flex;align-items:center;gap:8px;flex-wrap:wrap;padding-top:var(--app-content-padding);margin-top:var(--app-section-gap);border-top:1px solid var(--el-border-color-lighter)}
.binding-actions .el-button{margin:0}
@container (max-width:900px){.business-object-binding{grid-template-columns:repeat(2,minmax(0,1fr))}}
@container (max-width:480px){.business-object-binding{grid-template-columns:minmax(0,1fr)}}
.business-object-condition{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.business-object-condition>*{flex:1;min-width:100px}
@media(max-width:700px){.business-object-binding{grid-template-columns:minmax(0,1fr)}.object-config-toolbar>.el-button{min-height:44px}}
</style>
