package com.appnexus.masterdata.adapter.web.product;
import com.appnexus.masterdata.api.product.*;
import com.appnexus.contracts.operation.*;import com.appnexus.contracts.workflow.*;import com.appnexus.masterdata.api.masterdata.MasterData;import com.appnexus.platform.tenant.VerifiedTenantContext;import jakarta.servlet.http.HttpServletRequest;import java.util.*;import org.springframework.web.bind.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
/** 商品审核入口仅在已有审批引擎启用时装配，不提供模拟审批。 */
@RestController @ConditionalOnProperty(name="app.workflow.engine.enabled",havingValue="true") @RequestMapping("/api/master-data/product")
public final class ProductApprovalController {
 private final ProductApprovalManagement service;
 /** @param service 既有审批契约适配器 */
 public ProductApprovalController(ProductApprovalManagement service,@org.springframework.beans.factory.annotation.Qualifier("productApprovalDeclaration") com.appnexus.contracts.businessobject.BusinessObjects.Provider provider,tools.jackson.databind.json.JsonMapper json){
     this.service=service;this.access=provider.fieldModel().orElseThrow().operations().get("submit");this.json=json;
 }
 private final com.appnexus.contracts.businessobject.ObjectFieldModel.Access access;
 private final tools.jackson.databind.json.JsonMapper json;
 /** 当前商品版本及申请组织；组织须为当前有效任职，不能伪造审批路由。 */
 public record Submit(Long version,String organizationId){}
 /** 提交行为由唯一业务Provider声明，接口只引用；Idempotency-Key必须规范UUID。 */
 @PostMapping("/{id}/approval") @OperationBinding(id="ProductApproval.submit",reference=true, enforceDeclaredPermission = true)
 public Object submit(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> input){
     Map<String,Object> logical=new LinkedHashMap<>(input);
     if(logical.containsKey("basisVersion"))throw invalid();
     if(logical.containsKey("version"))logical.put("basisVersion",logical.remove("version"));
     if(!access.accepts(logical,""))throw invalid();
     Submit command;
     try{command=json.convertValue(input,Submit.class);}
     catch(IllegalArgumentException | tools.jackson.core.JacksonException failure){throw invalid();}
     if(command.version()==null)throw invalid();
     Object result=service.submit(tenant(r),workflow(r,true),id,command.version(),command.organizationId());
     if(!(result instanceof Map<?,?> row))throw new IllegalStateException("商品审批回执类型不符");
     Map<String,Object> reply=new LinkedHashMap<>();
     if(access.readable().contains("id"))reply.put("id",row.get("id"));
     if(access.readable().contains("instanceId"))reply.put("instanceId",row.get("instanceId"));
     if(access.readable().contains("productVersion"))reply.put("version",row.get("version"));
     return reply;
 }
 private static MasterData.Rejection invalid(){return new MasterData.Rejection(400,"PRODUCT_INPUT_INVALID");}
 /** 原商品读取权限内审批轮次和四审计，不暴露任意对象申请。 */
 @GetMapping("/{id}/approvals") @RecordAuditSource(table="md_product_approval") @OperationBinding(id="Product.readApprovals", reference=true, enforceDeclaredPermission = true)
 public Object list(HttpServletRequest r,@PathVariable String id){return service.list(tenant(r),id);}
 /** 审批组织候选沿用平台有效任职，不开放整个组织目录。 */
 @GetMapping("/approval-organizations") @OperationBinding(id="Product.readApprovalOrganizations", reference=true, enforceDeclaredPermission = true)
 public Object organizations(HttpServletRequest r){return service.organizations(workflow(r,false));}
 /** 任务受限原文读取；领域按当前有效任务复核，不凭请求ID扩大商品读取权。 */
 @GetMapping("/approval-requests/{id}") @OperationBinding(id="Product.readApprovalSnapshot", reference=true, eligibility=OperationBinding.Eligibility.OBJECT)
 public Object detail(HttpServletRequest r,@PathVariable String id,@RequestParam(required=false) String taskId){return service.detail(tenant(r),workflow(r,false),id,taskId);}
 private static VerifiedTenantContext tenant(HttpServletRequest r){if(!(r.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext c))throw new MasterData.Rejection(403,"MASTER_DATA_DENIED");return c;}
 private static WorkflowContext workflow(HttpServletRequest r,boolean write){if(!(r.getAttribute(WorkflowContext.class.getName()) instanceof WorkflowContext c))throw new MasterData.Rejection(403,"MASTER_DATA_DENIED");String key=write?r.getHeader("Idempotency-Key"):c.requestId();try{UUID.fromString(key);}catch(Exception e){throw new MasterData.Rejection(400,"PRODUCT_INPUT_INVALID");}return new WorkflowContext(c.tenantId(),c.actorId(),key,c.personId(),c.organizationId());}
}
