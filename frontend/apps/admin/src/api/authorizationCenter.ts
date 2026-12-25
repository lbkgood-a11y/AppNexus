import {http} from "@/utils/http";import type {AuthorizationAssignment,AuthorizationCenterApi,PermissionItem,ScopeSupport,FieldDescriptor,DataRecordSearch,SubjectGroupApi} from "@appnexus/authorization";
/** 只使用受原业务操作与行范围保护的固定目录，授权编辑器不额外授予查阅权。 */
const recordPaths:Readonly<Record<string,string>>=Object.freeze({
 "masterdata.partner":"/api/master-data/partner",
 "masterdata.warehouse":"/api/master-data/warehouse",
 "masterdata.product":"/api/master-data/product",
 "masterdata.person":"/api/master-data/person",
 "organization.unit":"/api/organization/domain/units"
});
type RecordName={id:string;code:string;name:string};
const recordName=(row:RecordName)=>({id:row.id,name:row.code+" · "+row.name});
const recordSearch:DataRecordSearch={
 resources:Object.keys(recordPaths),
 async resolve(resource,ids){
  if(!Object.hasOwn(recordPaths,resource)||ids.length>100||ids.some(id=>!/^[0-9a-f-]{36}$/i.test(id)))return [];
  const result=await http.request<{recordReferences:{id:string;name?:string}[]}>
    ("get","/api/access/data-policy-metadata",{params:{recordResource:resource,recordIds:ids.join(",")}});
  return result.recordReferences.flatMap(row=>row.name?[{id:row.id,name:row.name}]:[]);
 },
 async search(resource,query,page){
  if(!Object.hasOwn(recordPaths,resource)||query.length>200||!Number.isInteger(page)||page<1)throw new Error("DATA_RECORD_QUERY_INVALID");
  const path=recordPaths[resource];
  if(resource==="organization.unit"){
   const keyword=query.trim().toLocaleLowerCase();
   const rows=(await http.request<RecordName[]>("get",path)).filter(row=>
     row.code.toLocaleLowerCase().includes(keyword)||row.name.toLocaleLowerCase().includes(keyword));
   return {items:rows.slice((page-1)*20,page*20).map(recordName),total:rows.length};
  }
  const result=await http.request<{rows:RecordName[];total:number}>("get",path,{params:{keyword:query,page,size:20}});
  return {items:result.rows.map(recordName),total:result.total};
 }
};
const tenantSubjectGroups:SubjectGroupApi={
 list:(query,enabled,page,pageSize=20)=>http.request("get","/api/access/groups",{params:{query,enabled,page,pageSize}}),
 detail:id=>http.request("get","/api/access/groups/"+encodeURIComponent(id)),
 create:input=>http.mutate("post","/api/access/groups",{data:input}),
 update:(id,input)=>http.mutate("put","/api/access/groups/"+encodeURIComponent(id),{data:input}),
 setStatus:(id,input)=>http.mutate("patch","/api/access/groups/"+encodeURIComponent(id)+"/status",{data:input}),
 remove:(id,input)=>http.mutate("post","/api/access/groups/"+encodeURIComponent(id)+"/delete",{data:input}),
 replaceMembers:(id,input)=>http.mutate("put","/api/access/groups/"+encodeURIComponent(id)+"/members",{data:input}),
 replaceRoles:(id,input)=>http.mutate("put","/api/access/groups/"+encodeURIComponent(id)+"/roles",{data:input})
};
/** 授权全量覆盖写入统一走 http.mutate 附带会话 CSRF；角色版本用于并发控制，不是权限凭据。 */
function api(base:string,catalog:string,metadata:string,organizations=false):AuthorizationCenterApi{return{groups:organizations?tenantSubjectGroups:undefined,recordSearch:organizations?recordSearch:undefined,conditionOptions:organizations?()=>http.request("get",metadata+"?conditionOptions=true"):undefined,declarations:organizations?()=>http.request("get",metadata+"?declarations=true"):undefined,templates:{list:role=>http.request("get",base+"/"+encodeURIComponent(role)+"/policy-templates"),save:(role,name)=>http.mutate("post",base+"/"+encodeURIComponent(role)+"/policy-templates",{data:{name}}),apply:(role,templateId,version,reason)=>http.mutate("post",base+"/"+encodeURIComponent(role)+"/policy-template-application",{data:{templateId,version,reason}})},menus:()=>http.request("get",organizations?"/api/access/authorization-navigation":"/bff/platform/authorization-navigation"),permissions:()=>http.request<PermissionItem[]>("get",catalog),metadata:()=>http.request<ScopeSupport[]>("get",metadata),fields:()=>http.request<FieldDescriptor[]>("get",metadata.replace("data-policy-metadata","field-policy-metadata")),assignment:role=>http.request<AuthorizationAssignment>("get",base+"/"+encodeURIComponent(role)+"/permissions"),replace:(role,input)=>http.mutate<AuthorizationAssignment>("put",base+"/"+encodeURIComponent(role)+"/permissions",{data:input}),organizationOptions:organizations?()=>http.request("get",metadata+"?organizations=true"):undefined};}
export const tenantAuthorizationApi=api("/api/access/roles","/api/access/permissions","/api/access/data-policy-metadata",true);
export const platformAuthorizationApi=api("/bff/platform/roles","/bff/platform/permissions?scopeType=PLATFORM","/bff/platform/data-policy-metadata?scopeType=PLATFORM");

import type { SubjectAuthorizationApi, SubjectAssignment, EffectivePermission, RoleSubjectItem } from "@appnexus/authorization";
import { administrationApi } from "./administration";

/** 主体路径由管理域入口固定；租户自助请求不发送 tenantId，服务端逐次校验上下文。 */
function subjectApi(
  base: string,
  subjects: SubjectAuthorizationApi["subjects"],
  roleMembers?: SubjectAuthorizationApi["roleMembers"]
): SubjectAuthorizationApi {
  const path = (id: string) => base + "/" + encodeURIComponent(id);
  return {
    subjects,
    roleMembers,
    diagnostics:id=>http.request("get",path(id)+"/operation-diagnostics"),
    assignment: id => http.request<SubjectAssignment>("get", path(id) + "/roles"),
    effective: id => http.request<EffectivePermission[]>("get", path(id) + "/effective-permissions"),
    replace: (id, input) => http.mutate<SubjectAssignment>("put", path(id) + "/roles", { data: input })
  };
}
/** 平台目录每页 20 条，显示真实账号状态，不把平台角色分配到租户成员。 */
export const platformSubjectAuthorizationApi = subjectApi(
  "/bff/platform/users",
  async (page, query) => {
    const result = await administrationApi.users(page, query);
    return { total: result.total, items: result.items.map(item => ({ id: item.id, name: item.displayName, detail: item.username, enabled: item.enabled })) };
  },
  async (roleId, page, query, pageSize = 20) => {
    const result = await http.request<{ items: RoleSubjectItem[]; total: number }>(
      "get",
      "/bff/platform/roles/" + encodeURIComponent(roleId) + "/accounts",
      { params: { query, page, pageSize } }
    );
    return { items: result.items, total: result.total };
  }
);
/** 使用授权中心自己的租户账号目录；关联角色成员直接走服务端分页查询，消除 N+1 风暴。 */
export const tenantSubjectAuthorizationApi = subjectApi(
  "/api/access/members",
  async (page, query) => {
    const members = (await http.request<{memberId:string;displayName:string}[]>("get","/api/access/member-options")).map(item=>({id:item.memberId,displayName:item.displayName}));
    const matched = members.filter(item => item.displayName.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase()));
    return { total: matched.length, items: matched.slice((page - 1) * 20, page * 20).map(item => ({ id: item.id, name: item.displayName })) };
  },
  async (roleId, page, query, pageSize = 20) => {
    const result = await http.request<{ items: RoleSubjectItem[]; total: number }>(
      "get",
      "/api/access/roles/" + encodeURIComponent(roleId) + "/members",
      { params: { query, page, pageSize } }
    );
    return { items: result.items, total: result.total };
  }
);

/** 成员独立范围接口使用可信租户会话，完整快照写入通过 http.mutate 附带会话 CSRF。 */
tenantSubjectAuthorizationApi.grants = {
  get: member => http.request("get", "/api/access/members/" + encodeURIComponent(member) + "/authorizations"),
  replace: (member, input) =>
    http.mutate("put", "/api/access/members/" + encodeURIComponent(member) + "/authorizations", { data: input })
};
