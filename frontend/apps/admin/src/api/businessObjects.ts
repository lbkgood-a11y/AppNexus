import { http } from "@/utils/http";
import type { BusinessObjectApi } from "@appnexus/business-object";

/** 写入沿用统一 CSRF/租户上下文，不对配置修改进行自动重试。 */
async function write(method:"put"|"post",path:string,data:unknown) {
  const csrf=await http.request<{token:string;headerName:string}>("get","/bff/csrf");
  return http.request(method,path,{data,headers:{[csrf.headerName]:csrf.token}});
}
/** 管理模式由构建入口确定，平台接口仍由服务端验证管理员。 */
export function businessObjectApi(platform=false):BusinessObjectApi {
  const base=platform?'/bff/platform/business-objects':'/api/business-objects';const id=encodeURIComponent;
  return {
    capabilities:()=>http.request('get',base+'/capabilities'),
    noticeOptions:async number=>{
      const page=await http.request<{rows:{noticeId:string;documentNo:string}[]}>('get','/api/bulk-inbound-notices',
        {params:{documentNo:number,page:1,pageSize:20}});
      return page.rows.map(({noticeId,documentNo})=>({noticeId,documentNo}));
    },
    operationPlans:type=>http.request('get',`${base}/${id(type)}/operation-plans`),
    traceOperations:(type,trace)=>http.request('get',`${base}/${id(type)}/operation-plans/traces/${id(trace)}`),
    release:(type,input)=>write('put',`${base}/${id(type)}/release`,input),
    publishOperations:(type,input)=>write('put',`${base}/${id(type)}/operation-plans`,input),
    creationPlan:type=>http.request('get',`${base}/${id(type)}/creation-plan`),
    publishCreation:(type,rule)=>write('put',`${base}/${id(type)}/creation-plan`,rule),
    studio:type=>http.request('get',`${base}/${id(type)}/studio`),
    configureStudio:(type,input)=>write('put',`${base}/${id(type)}/studio`,input),
    recordOptions:(type,record,supplementalOnly)=>http.request('get',`${base}/${id(type)}/studio/${id(record)}${supplementalOnly?'?supplementalOnly=true':''}`),
    saveAttribute:(type,record,input,supplementalOnly)=>write('put',`${base}/${id(type)}/studio/${id(record)}${supplementalOnly?'?supplementalOnly=true':''}`,input) as ReturnType<BusinessObjectApi['saveAttribute']>,
    runLink:(type,record,input)=>write('post',`${base}/${id(type)}/studio/${id(record)}/runs`,input) as Promise<string>,
    codingRules:()=>http.request('get','/api/coding-rules'),
    saveCodingRule:(key,input)=>write('put',`/api/coding-rules/${id(key)}`,input),
    codingRuleOptions:type=>http.request('get',`/api/business-objects/${id(type)}/coding-rules`),
    encoders:type=>http.request('get',`/api/business-objects/${id(type)}/encoders`),
    saveEncoder:(type,key,input)=>write('put',`/api/business-objects/${id(type)}/encoders/${id(key)}`,input),
    readiness:type=>http.request('get',`/api/business-objects/${id(type)}/readiness`),
    pageRelationships:type=>http.request('get',`${base}/${id(type)}/page-relationships`),
    controlPage:(type,revision,operationId,enabled,reason)=>write('put',`${base}/${id(type)}/page-controls`,{revision,operationId,enabled,reason}) as ReturnType<BusinessObjectApi['controlPage']>,
    catalog:()=>http.request('get',base),
    activate:(type,revision,enabled)=>write('put',`${base}/${id(type)}/state`,{revision,enabled}),
    tenants:async()=>{const rows:{id:string;name:string}[]=[];let page=1;let total=0;
      do {const result=await http.request<{items:{id:string;name:string}[];total:number}>('get','/bff/platform/tenants',{params:{page,size:100,query:''}});rows.push(...result.items);total=result.total;page++;if(!result.items.length)break;}while(rows.length<total);return rows;},
    grants:type=>http.request('get',`${base}/${id(type)}/grants`),
    grant:(type,tenant,enabled)=>write('put',`${base}/${id(type)}/grants/${id(tenant)}`,{enabled,revision:0}),
    configuration:type=>http.request('get',`${base}/${id(type)}/configuration`),
    workflows:(type,operationCode)=>http.request('get',`${base}/${id(type)}/workflows`,{params:{operationCode}}),
    scenes:(type,operationCode)=>http.request('get',`${base}/${id(type)}/print-scenes`,{params:{operationCode}}),
    save:(type,revision,bindings)=>write('put',`${base}/${id(type)}/configuration`,{revision,bindings}),
    publish:(type,revision)=>write('post',`${base}/${id(type)}/configuration:publish`,{revision})
  };
}
