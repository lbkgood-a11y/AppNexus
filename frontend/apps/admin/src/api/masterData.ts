import { createAccountingGroupApi, type AccountingGroupApi } from "@appnexus/master-data/accounting-group";
import { executeObjectCommand, issueObjectCode, listCodingOptions } from "./objectExecution";
import { http } from "@/utils/http";
import { masterDataOperations, type MasterDataApi, type MasterDataKind } from "@appnexus/master-data";
/** 固定主数据路径，租户与操作者只由服务端会话确定。 */
const path=(kind:MasterDataKind,id?:string)=>"/api/master-data/"+kind+(id?"/"+encodeURIComponent(id):"");
/** 核算组独立 API 适配器；沿用宿主 CSRF 与可信租户上下文。 */
export const accountingGroupApi: AccountingGroupApi = createAccountingGroupApi(http);
/** 写入使用当前会话 CSRF；版本防覆盖，重复编码防重复创建，不自动重放写请求。 */
async function mutate<T>(method:"post"|"put"|"delete",url:string,data:object):Promise<T>{
  const csrf=await http.request<{headerName:string;token:string}>("get","/bff/csrf");
  return http.request<T>(method,url,{data,headers:{[csrf.headerName]:csrf.token}});
}
/** 真实后端适配器；操作入口来自统一准入，读取及写入仍在业务服务复核。 */
export const masterDataApi:MasterDataApi={
  codingOptions:listCodingOptions,
  issueCode:issueObjectCode,
  partnerAccess:(organizationAction)=>http.request("get",path("partner"),{params:{dataAccess:true,organizationAction}}),
  geographyDirectory:kind=>http.request("get",path(kind),{params:{geography:true}}),
  readPartner:async id=>{const result=await http.request<{rows:import("@appnexus/master-data").MasterDataRow[]}>("get",path("partner"),{params:{id,page:1,size:1}});if(!result.rows[0])throw new Error("MASTER_DATA_CHANGED");return result.rows[0];},
  readWarehouse:async id=>{const result=await http.request<{rows:import("@appnexus/master-data").MasterDataRow[]}>("get",path("warehouse"),{params:{id,page:1,size:1}});if(!result.rows[0])throw new Error("MASTER_DATA_CHANGED");return result.rows[0];},
  warehouseMapConfig:()=>http.request("get","/api/maps/_AMapService/configuration"),
  warehouseOrganizations:organizationAction=>http.request("get",path("warehouse"),{params:{organizationAction}}),
  warehouseOptions:()=>http.request("get",path("warehouse"),{params:{options:true}}),
  warehouseFieldRestrictions:()=>http.request("get",`${path("warehouse")}/field-restrictions`),
  partnerOptions:()=>http.request("get",path("partner"),{params:{options:true}}),
  geographyOptions:(kind,query)=>http.request("get",path(kind),{params:{standards:true,...query}}),
  geographyTree:(kind,query)=>http.request("get",path(kind),{params:{tree:true,...query}}),
  operations:()=>http.request<string[]>("get","/api/operation-decisions"),
  list:(kind,query)=>http.request("get",path(kind),{params:query}),
  create:(kind,input)=>mutate("post",path(kind),input),
  update:(kind,id,input)=>mutate("put",path(kind,id),input),
  statusHistory:(kind,id,page,size)=>http.request("get",path(kind,id)+"/status-history",{params:{page,size}}),
  /** 客商启停复用对象命令。依据版本和原命令版本同时传递，服务端仍在原事务核对范围、版本和历史。 */
  async setStatus(kind,id,input) {
    if (kind !== "partner") return mutate("put",path(kind,id)+"/status",input);
    await executeObjectCommand("/api/business-object-executions", {
      objectType: "BusinessPartner",
      operationCode: "setStatus",
      operationId: masterDataOperations.partner.setStatus,
      objectId: id,
      basisVersion: input.version,
      command: input
    });
  }
};

