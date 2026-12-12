package com.appnexus.platform.managementapi.businessobject;

import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.workflow.WorkflowContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import com.appnexus.platform.businessobject.BusinessObjectManagement.Attribute;
import com.appnexus.platform.businessobject.BusinessObjectManagement.Extension;
import java.util.function.Supplier;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 管理 HTTP 适配；平台入口不要求选租户，租户入口只接受宿主验证上下文，Cookie 写请求保留 CSRF。 */
@RestController
public final class BusinessObjectController {
  private final com.appnexus.platform.businessobject.BusinessObjectManagement service;
  private final com.appnexus.platform.businessobject.CapabilityRegistry capabilities;
  private final tools.jackson.databind.json.JsonMapper json=tools.jackson.databind.json.JsonMapper.builder().build();
  /** @param service 统一对象管理入口 @param capabilities 受信能力装配目录 */
  public BusinessObjectController(com.appnexus.platform.businessobject.BusinessObjectManagement service,
      com.appnexus.platform.businessobject.CapabilityRegistry capabilities){this.service=service;this.capabilities=capabilities;}
  /** 平台只读装配目录，可查看尚无引用的专业能力，不能读取租户业务数据。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.capabilities",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/bff/platform/business-objects/capabilities")
  public Object capabilities(HttpServletRequest r){return reply(()->capabilities.list(context(r,true),true));}
  /** 当前租户只返回可见对象实际引用的专业能力。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.tenantCapabilities",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/api/business-objects/capabilities")
  public Object tenantCapabilities(HttpServletRequest r){return reply(()->capabilities.list(context(r,false),false));}
  /** 目录激活参数；revision 为读取的非负版本，enabled 显式提交。 */
  public record State(long revision, boolean enabled) {}
  /** 草稿参数；revision 首次为 -1，后续为读取值，bindings 必须非空。 */
  public record Draft(long revision,List<Binding> bindings) {}
  /** 发布请求；revision 为草稿读取版本，避免覆盖其他管理人员修改。 */
  public record Publish(long revision) {}
  /** 入口控制参数；首次版本 -1，原因必填且最多 200 字，禁用只影响新命令。 */
  public record PageControl(long revision,String operationId,boolean enabled,String reason) {}
  /** 已接入操作只读目录，不向平台开放任意关系编辑。 */

 @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.relationships", reference=true)
  @GetMapping("/bff/platform/business-objects/{type}/page-relationships")
  public Object relationships(HttpServletRequest r,@PathVariable String type){return reply(()->service.pageRelationships(context(r,true),type));}
  /** 独立启停入口，需平台权限并记录原因及版本。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.control", reference=true)
  @PutMapping("/bff/platform/business-objects/{type}/page-controls")
  public Object control(HttpServletRequest r,@PathVariable String type,@RequestBody Map<String,Object> raw){return reply(()->{var input=BusinessObjectFieldModel.bind("control",raw,PageControl.class,json);service.controlPage(context(r,true),type,input.revision(),input.operationId(),input.enabled(),input.reason());return service.pageRelationships(context(r,true),type);});}
  /** 远程业务只提交非敏感可信依据；身份和租户由 OAuth 认证链固定，不接受 body 覆盖。 */
  public record ResolveInput(String objectType,String operationCode,String objectId,long basisVersion,Map<String,String> facts) {}
  /** 专用服务入口；普通浏览器会话不能伪装业务提供器提交任意依据。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.resolveIntegration", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @PostMapping("/api/business-objects/integration/resolutions")
  public Object resolve(HttpServletRequest r,@RequestBody Map<String,Object> raw){return reply(()->{
    if(!(r.getAttribute(Context.class.getName()) instanceof Context c))throw new SecurityException();
    String key=r.getHeader("Idempotency-Key");UUID.fromString(key);
    var input=BusinessObjectFieldModel.bind("resolveIntegration",raw,ResolveInput.class,json);
    return service.resolveOperation(new Context(c.tenantId(),c.actorId(),key),input.objectType(),input.operationCode(),input.objectId(),input.basisVersion(),input.facts());
  });}
  /** 平台业务对象目录，包含未激活代码声明。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.catalog", reference=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="business_object_type",key="object_type",id="descriptor.objectType",binaryKey=false,tenant=false)
 @GetMapping("/bff/platform/business-objects")
  public Object catalog(HttpServletRequest r) {return reply(()->service.catalog(context(r,true),true));}
  /** 平台统一查看工作流及打印投影与驱动协议，不重复定义服务专属业务契约。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.contracts", reference=true)
  @GetMapping("/bff/platform/interaction-contracts")
  public Object contracts(HttpServletRequest r){return reply(()->{service.catalog(context(r,true),true);return service.contracts();});}
  /** 激活或停用系统目录，不影响已经运行的结果回写。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.state", reference=true)
  @PutMapping("/bff/platform/business-objects/{type}/state")
  public Object state(HttpServletRequest r,@PathVariable String type,@RequestBody Map<String,Object> raw) {return reply(()->{var input=BusinessObjectFieldModel.bind("state",raw,State.class,json);service.activate(context(r,true),type,input.revision(),input.enabled());return Map.of();});}
  /** 类型的租户授权清单。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.grants", reference=true)
  @GetMapping("/bff/platform/business-objects/{type}/grants")
  @com.appnexus.contracts.operation.RecordAuditNames(paths={"audit"},platform=true)
  public Object grants(HttpServletRequest r,@PathVariable String type) {return reply(()->service.grants(context(r,true),type));}
  /** 授权现有租户；租户存在性由平台公开目录在管理端选取，服务侧仍校验 UUID。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.grant", reference=true)
  @PutMapping("/bff/platform/business-objects/{type}/grants/{tenant}")
  public Object grant(HttpServletRequest r,@PathVariable String type,@PathVariable String tenant,@RequestBody Map<String,Object> raw) {return reply(()->{var input=BusinessObjectFieldModel.bind("grant",raw,State.class,json);service.grant(context(r,true),type,tenant,input.enabled());return Map.of();});}
  /** 租户管理角色可见的已授权业务对象。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.tenantCatalog", reference=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="business_object_type",key="object_type",id="descriptor.objectType",binaryKey=false,tenant=false)
 @GetMapping("/api/business-objects")
  public Object tenantCatalog(HttpServletRequest r) {return reply(()->service.catalog(context(r,false),false));}
  /** 静态配置及瞬时渲染依赖检查，不能代替执行时校验。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.readiness", reference=true)
  @GetMapping("/api/business-objects/{type}/readiness")
  public Object readiness(HttpServletRequest r,@PathVariable String type){return reply(()->service.readiness(context(r,false),type));}
  /** 打印行为只选择同租户兼容场景，不读取业务数据。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.printScenes", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @GetMapping("/api/business-objects/{type}/print-scenes")
  public Object scenes(HttpServletRequest r,@PathVariable String type,@RequestParam String operationCode){return reply(()->service.scenes(context(r,false),type,operationCode));}
  /** 配置草稿和发布版本。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.configuration", reference=true)
  @GetMapping("/api/business-objects/{type}/configuration")
  @com.appnexus.contracts.operation.RecordAuditNames(paths={"audit","publishedHistory.audit"})
  public Object configuration(HttpServletRequest r,@PathVariable String type) {return reply(()->service.configuration(context(r,false),type));}
  /**
   * 仅返回当前行为审批契约兼容的发布流程。
   * @param operationCode 已登记行为编码，必填；服务端不推断默认行为
   */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.workflowOptions", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @GetMapping("/api/business-objects/{type}/workflows")
  public Object options(HttpServletRequest r,@PathVariable String type,@RequestParam String operationCode) {return reply(()->service.options(context(r,false),type,operationCode));}
  /** 保存草稿不直接生效。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.save", reference=true)
  @PutMapping("/api/business-objects/{type}/configuration")
  public Object save(HttpServletRequest r,@PathVariable String type,@RequestBody Map<String,Object> raw) {return reply(()->{var input=BusinessObjectFieldModel.bind("save",raw,Draft.class,json);service.save(context(r,false),type,input.revision(),input.bindings());return Map.of();});}
  /** 完整校验后原子发布。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.publish", reference=true)
  @PostMapping("/api/business-objects/{type}/configuration:publish")
  public Object publish(HttpServletRequest r,@PathVariable String type,@RequestBody Map<String,Object> raw) {return reply(()->{var input=BusinessObjectFieldModel.bind("publish",raw,Publish.class,json);service.publish(context(r,false),type,input.revision());return Map.of();});}

  private Context context(HttpServletRequest r,boolean global) {
    if(global) {if(r.getUserPrincipal()==null)throw new SecurityException();return new Context(null,r.getUserPrincipal().getName(),UUID.randomUUID().toString());}
    if(!(r.getAttribute(WorkflowContext.class.getName()) instanceof WorkflowContext c))throw new SecurityException();
    return new Context(c.tenantId(),c.actorId(),c.requestId());
  }
  private Object reply(Supplier<Object> action) {
    try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get());}
    catch(Rejection e){return problem(e.status(),e.getMessage());}
    catch(com.appnexus.contracts.printing.PrintRejection e){return problem(e.status(),e.code());}
    catch(SecurityException e){return problem(403,"BUSINESS_OBJECT_ACCESS_DENIED");}
    catch(IllegalArgumentException|NullPointerException e){return problem(400,"BUSINESS_OBJECT_INPUT_INVALID");}
  }
  private Object problem(int status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(Map.of("status",status,"code",code));}

  /** 只允许可信会话中的账号、租户、人员和组织，用户不得覆盖。 */
  private Context ctx(HttpServletRequest r){
    if(!(r.getAttribute(WorkflowContext.class.getName()) instanceof WorkflowContext c))throw new SecurityException();
    return new Context(c.tenantId(),c.actorId(),c.requestId(),c.personId(),c.organizationId());
  }
  /** revision 为已读的协作开关修订号，command 包含稳定 UUID 请求键。 */
  public record Execution(long revision,LinkInput command){}
  /** 读取扩展及运行日志，统一配置权限不替代实际记录和目标操作授权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.studio",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/api/business-objects/{type}/studio")
  public Object studio(HttpServletRequest r,@PathVariable String type){return reply(()->service.studio(ctx(r),type));}
  /** 维护扩展与协作开关，统一配置权限不替代实际记录和目标操作授权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.configureStudio",reference=true,enforceDeclaredPermission=true)
  @PutMapping("/api/business-objects/{type}/studio")
  public Object configureStudio(HttpServletRequest r,@PathVariable String type,@RequestBody Map<String,Object> raw){return reply(()->{var input=BusinessObjectFieldModel.bind("configureStudio",raw,Extension.class,json);service.configureStudio(ctx(r),type,input);return Map.of();});}
  /** 读取原单补充属性与字段定义，按目标业务对象记录及下游操作授权执行，不要求配置管理权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.recordOptions",reference=true,eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @GetMapping("/api/business-objects/{type}/studio/{record}")
  public Object recordOptions(HttpServletRequest r,@PathVariable String type,@PathVariable UUID record,@RequestParam(defaultValue="false") boolean supplementalOnly){return reply(()->service.recordOptions(ctx(r),type,record,supplementalOnly));}
  /** 保存原单补充属性，按目标业务对象记录及字段保护授权执行，不要求配置管理权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.saveAttribute",reference=true,eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @PutMapping("/api/business-objects/{type}/studio/{record}")
  public Object saveAttribute(HttpServletRequest r,@PathVariable String type,@PathVariable UUID record,@RequestBody Map<String,Object> raw,@RequestParam(defaultValue="false") boolean supplementalOnly){return reply(()->{var input=BusinessObjectFieldModel.bind("saveAttribute",raw,Attribute.class,json);var task=service.saveAttribute(ctx(r),type,record,input,supplementalOnly);return task==null?Map.of():Map.of("taskId",task);});}
  /** 执行跨对象协作，按目标业务操作权限执行，不要求配置管理权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.runLink",reference=true,eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @PostMapping("/api/business-objects/{type}/studio/{record}/runs")
  public Object runLink(HttpServletRequest r,@PathVariable String type,@PathVariable UUID record,@RequestBody Map<String,Object> raw){return reply(()->{var input=BusinessObjectFieldModel.bind("runLink",raw,Execution.class,json);return service.runLink(ctx(r),type,record,input.revision(),input.command());});}

  /** 读取本租户可以组合的创建事件和目标，不返回业务原文。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.creationPlan",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/api/business-objects/{type}/creation-plan")
  public Object creationPlan(HttpServletRequest r,@PathVariable String type){return reply(()->service.creationPlan(ctx(r),type));}

  /** 停用只需当前版本和显式的 false。发布必须提供双端版本，禁止缺省值隐式停用。 */
  public record CreationRequest(Long revision,Boolean enabled,String target,Integer sourceVersion,Integer targetVersion,
                                Map<String,String> mapping,String codeSuffix,String nameSuffix){
    /** @return 受控的内部发布指令；停用时服务端只使用已保存快照 */
    com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule rule(){
      if(revision==null||enabled==null||enabled&&(sourceVersion==null||targetVersion==null))
        throw new Rejection(400,"BUSINESS_OBJECT_INPUT_INVALID");
      return new com.appnexus.platform.businessobject.BusinessObjectManagement.CreationRule(
          revision,enabled,target,enabled?sourceVersion:0,enabled?targetVersion:0,mapping,codeSuffix,nameSuffix);
    }
  }
  /** 仅允许发布已声明映射，真实执行时仍独立验证实际操作者。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.publishCreation",reference=true,enforceDeclaredPermission=true)
  @PutMapping("/api/business-objects/{type}/creation-plan")
  public Object publishCreation(HttpServletRequest r,@PathVariable String type,
      @RequestBody Map<String,Object> raw){
    return reply(()->{var request=BusinessObjectFieldModel.bind("publishCreation",raw,CreationRequest.class,json);service.publishCreation(ctx(r),type,request.rule());return Map.of();});
  }

  /** 租户配置人员读取已开放的操作及脱敏执行状态。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.operationPlans",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/api/business-objects/{type}/operation-plans")
  public Object operationPlans(HttpServletRequest r,@PathVariable String type){return reply(()->service.operationPlans(ctx(r),type));}

  /** 原子发布入口仅接收配置，身份和租户从可信会话取得。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.release",reference=true,enforceDeclaredPermission=true)
  @PutMapping("/api/business-objects/{type}/release")
  public Object release(HttpServletRequest r,@PathVariable String type,
      @RequestBody Map<String,Object> raw){
    return reply(()->{var input=BusinessObjectFieldModel.bind("release",raw,com.appnexus.platform.businessobject.BusinessObjectManagement.Release.class,json);service.release(ctx(r),type,input);return Map.of();});
  }

  /** 每个来源操作按独立修订号发布，不能从浏览器直接执行分支。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.publishOperations",reference=true,enforceDeclaredPermission=true)
  @PutMapping("/api/business-objects/{type}/operation-plans")
  public Object publishOperations(HttpServletRequest r,@PathVariable String type,
      @RequestBody Map<String,Object> raw){
    return reply(()->{var plan=BusinessObjectFieldModel.bind("publishOperations",raw,com.appnexus.platform.businessobject.BusinessObjectManagement.OperationPlan.class,json);service.publishOperations(ctx(r),type,plan);return Map.of();});
  }

  /** 仅返回当前租户有权管理的对象对应的节点摘要，不提供原单数据。 */
  @com.appnexus.contracts.operation.OperationBinding(id="BusinessObject.traceOperations",reference=true,enforceDeclaredPermission=true)
  @GetMapping("/api/business-objects/{type}/operation-plans/traces/{trace}")
  public Object traceOperations(HttpServletRequest r,@PathVariable String type,@PathVariable UUID trace){
    return reply(()->service.traceOperations(ctx(r),type,trace));
  }
}
