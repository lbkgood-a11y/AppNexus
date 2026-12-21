import {beforeEach,describe,expect,it,vi} from "vitest";
import type {MenuNode} from "@appnexus/configuration";

const state=vi.hoisted(()=>({
  get:vi.fn(),remove:vi.fn(),add:vi.fn(),tags:[] as any[],store:{navigationReady:false,cachePageList:[] as any[],handleWholeMenus:vi.fn()},
  tenant:{value:undefined as any},path:"/welcome"
}));
vi.mock("@/api/routes",()=>({getNavigation:state.get}));
vi.mock("@/router",()=>({router:{addRoute:state.add,currentRoute:{value:{path:state.path}},replace:vi.fn()}}));
vi.mock("./utils",()=>({addPathMatch:vi.fn()}));
vi.mock("@/utils/tenantContext",()=>({currentTenant:state.tenant}));
vi.mock("@/store/modules/permission",()=>({usePermissionStoreHook:()=>state.store}));
vi.mock("@/store/modules/multiTags",()=>({useMultiTagsStoreHook:()=>({multiTags:state.tags,handleTags:(_mode:string,tags:any[])=>{state.tags=tags;}})}));
import {loadNavigation,resetNavigation,canVisitBusinessPath} from "./navigation";

/** 路由生命周期验证：覆盖撤权清理和异步上下文竞争，不以菜单截图代替状态验证。 */
describe("navigation lifecycle",()=>{
  const page:MenuNode={id:"organization",type:"MENU",code:"org",titleZh:"组织",titleEn:"Organizations",path:"/organization/manage",
    component:"organization/index",scope:"TENANT",sortOrder:1,visible:false,enabled:true,version:0};
  beforeEach(()=>{resetNavigation();vi.clearAllMocks();state.tenant.value=undefined;state.tags=[];state.add.mockReturnValue(state.remove);});
  it("registers hidden pages and removes revoked routes, tags and cache",async()=>{
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[page]});
    await loadNavigation();
    expect(canVisitBusinessPath(page.path!)).toBe(true);
    expect(state.add).toHaveBeenCalledWith("Home",expect.objectContaining({name:"OrganizationManagement",meta:expect.objectContaining({showLink:false})}));
    state.tags=[{path:page.path},{path:"/account/profile"}];state.store.cachePageList=["OrganizationManagement"];
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[]});
    await loadNavigation(true);
    expect(state.remove).toHaveBeenCalled();
    expect(canVisitBusinessPath(page.path!)).toBe(false);
    expect(state.tags).toEqual([{path:"/account/profile"}]);
    expect(state.store.cachePageList).toEqual([]);
  });
  it("discards a late response after context reset",async()=>{
    let resolve!:(value:unknown)=>void;
    state.get.mockReturnValueOnce(new Promise(done=>{resolve=done;}));
    const old=loadNavigation();resetNavigation();
    resolve({tenantId:null,contextVersion:0,items:[page]});await old;
    expect(state.add).not.toHaveBeenCalled();
    expect(state.store.navigationReady).toBe(false);
  });
  it("does not install an unknown component or mismatched context",async()=>{
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[{...page,component:"remote/script"}]});
    await expect(loadNavigation()).rejects.toThrow("Unregistered");
    expect(state.add).not.toHaveBeenCalled();
    state.get.mockResolvedValueOnce({tenantId:"other",contextVersion:1,items:[]});
    await expect(loadNavigation()).rejects.toThrow("context");
  });
  it("keeps task workspace and designer as independent authorized routes",async()=>{
    const task={...page,id:"workflow",component:"workflow/index",path:"/workflow/center"};
    const designer={...page,id:"designer",component:"workflow/designer",path:"/workflow/designer",permission:"workflow:read"};
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[task,designer]});await loadNavigation();
    expect(canVisitBusinessPath(task.path)).toBe(true);expect(canVisitBusinessPath(designer.path)).toBe(true);
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[task]});await loadNavigation(true);
    expect(canVisitBusinessPath(task.path)).toBe(true);expect(canVisitBusinessPath(designer.path)).toBe(false);
  });
  it("restores one tag per warehousing and supply-chain workspace while preserving other cached tabs", async () => {
    const receipt = {...page, id:"receipt", component:"warehousing/inbound-receipt-orders",
      path:"/warehousing/inbound-receipt-orders"};
    const notice = {...page, id:"notice", component:"warehousing/inbound-notices", path:"/warehousing/inbound-notices"};
    const purchaseAgreement = {...page, id:"purchase-agreement", component:"supply-chain/purchase-agreements",
      path:"/supply-chain/purchase-agreements"};
    const other = {path:"/account/profile"};
    state.tags=[{path:receipt.path},other,{path:receipt.path,query:{document:"old"}},
      {path:notice.path,query:{number:"notice-1"}},{path:notice.path},
      {path:purchaseAgreement.path},{path:purchaseAgreement.path,query:{agreement:"id-1"}}];
    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[receipt,notice,purchaseAgreement]});

    await loadNavigation();

    expect(state.tags.map(tag=>tag.path)).toEqual([receipt.path,other.path,notice.path,purchaseAgreement.path]);
    expect(state.tags[2].query).toEqual({number:"notice-1"});
    expect(state.tags[0].meta).toMatchObject({dynamicLevel:1,reuseOnQueryChange:true});
    expect(state.tags[3].meta).toMatchObject({dynamicLevel:1,reuseOnQueryChange:true});
  });
  it("builds nested supply-chain -> agreements directory tree and hides empty directory", async () => {
    const supplyChain:MenuNode={id:"sc-root",parentId:null,type:"DIRECTORY",code:"builtin.navigation.supply-chain",
      titleZh:"供应链管理",titleEn:"Supply chain",icon:"ri/folder-line",scope:"TENANT",sortOrder:45,visible:true,enabled:true,version:0};
    const agreementsDir:MenuNode={id:"sc-agreements",parentId:"sc-root",type:"DIRECTORY",code:"builtin.navigation.supply-chain.agreements",
      titleZh:"协议管理",titleEn:"Agreement management",icon:"ri/folder-line",scope:"TENANT",sortOrder:1,visible:true,enabled:true,version:0};
    const purchase:MenuNode={...page,id:"sc-po",parentId:"sc-agreements",code:"builtin.navigation.supply-chain.purchase-agreements",
      titleZh:"采购协议",titleEn:"Purchase agreements",path:"/supply-chain/purchase-agreements",
      component:"supply-chain/purchase-agreements",sortOrder:1,visible:true};
    const sales:MenuNode={...page,id:"sc-so",parentId:"sc-agreements",code:"builtin.navigation.supply-chain.sales-agreements",
      titleZh:"销售协议",titleEn:"Sales agreements",path:"/supply-chain/sales-agreements",
      component:"supply-chain/sales-agreements",sortOrder:2,visible:true};
    const tripartite:MenuNode={...page,id:"sc-tp",parentId:"sc-agreements",code:"builtin.navigation.supply-chain.tripartite-agreements",
      titleZh:"三方协议",titleEn:"Tripartite agreements",path:"/supply-chain/tripartite-agreements",
      component:"supply-chain/tripartite-agreements",sortOrder:3,visible:true};

    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[supplyChain,agreementsDir,purchase,sales,tripartite]});
    await loadNavigation();
    expect(state.store.handleWholeMenus).toHaveBeenLastCalledWith([
      expect.objectContaining({
        meta:expect.objectContaining({title:expect.objectContaining({"zh-CN":"供应链管理"})}),
        children:[
          expect.objectContaining({
            meta:expect.objectContaining({title:expect.objectContaining({"zh-CN":"协议管理"})}),
            children:[
              expect.objectContaining({path:"/supply-chain/purchase-agreements"}),
              expect.objectContaining({path:"/supply-chain/sales-agreements"}),
              expect.objectContaining({path:"/supply-chain/tripartite-agreements"})
            ]
          })
        ]
      })
    ]);

    state.get.mockResolvedValueOnce({tenantId:null,contextVersion:0,items:[supplyChain,agreementsDir]});
    await loadNavigation(true);
    expect(state.store.handleWholeMenus).toHaveBeenLastCalledWith([]);
  });
});
