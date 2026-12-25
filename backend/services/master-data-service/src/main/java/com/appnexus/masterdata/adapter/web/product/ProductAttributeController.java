package com.appnexus.masterdata.adapter.web.product;
import com.appnexus.masterdata.api.masterdata.MasterData;
import com.appnexus.masterdata.api.product.*;
import com.appnexus.contracts.operation.*;import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;import com.appnexus.platform.tenant.VerifiedTenantContext;import jakarta.servlet.http.HttpServletRequest;import org.springframework.web.bind.annotation.*;import static com.appnexus.masterdata.api.product.ProductAttributeData.*;
/** 商品属性管理固定接口；修订发布后不可原地覆盖。 */
@RestController @RequestMapping("/api/master-data/product-attribute")

public final class ProductAttributeController {
 private final ProductAttributeManagement service; private final CatalogFieldProjection fields;
 /** @param service 商品配置用例 @param declaration 当前对象唯一字段声明 @param json 应用 JSON 映射器 */
 public ProductAttributeController(ProductAttributeManagement service,ProductAttributeDeclaration declaration,tools.jackson.databind.json.JsonMapper json){this.service=service;this.fields=new CatalogFieldProjection(declaration.fieldModel().orElseThrow(),json);}
 @RecordAuditSource(table="md_product_attribute_group") @GetMapping("/groups") @OperationBinding(id="ProductAttribute.listGroups", reference=true, enforceDeclaredPermission = true) public Object groups(HttpServletRequest r){return fields.rows("listGroups",(java.util.List<?>)service.groups(ctx(r)),"group.");}
 @PostMapping("/groups") @OperationBinding(id="ProductAttribute.createGroup", reference=true, enforceDeclaredPermission = true) public Object createGroup(HttpServletRequest r,@RequestBody java.util.Map<String,Object> body){
     var i=fields.input("createGroup",body,"group.",GroupInput.class);
     return fields.row("createGroup",service.createGroup(ctx(r),i),"group.");
 }
 @RecordAuditSource(table="md_product_attribute") @GetMapping("") @OperationBinding(id="ProductAttribute.list", reference=true, enforceDeclaredPermission = true) public Object attributes(HttpServletRequest r){return fields.rows("list",(java.util.List<?>)service.attributes(ctx(r)),"");}
 @PostMapping("") @OperationBinding(id="ProductAttribute.create", reference=true, enforceDeclaredPermission = true) public Object create(HttpServletRequest r,@RequestBody java.util.Map<String,Object> body){
     var i=fields.aliasedInput("create",body,java.util.Map.of("initialRevision","revision"),AttributeInput.class);
     return fields.row("create",service.createAttribute(ctx(r),i),"");
 }
 @PostMapping("/{id}/revisions") @OperationBinding(id="ProductAttribute.createRevision", reference=true, enforceDeclaredPermission = true) public Object revision(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var i=fields.input("createRevision",body,"revision.",RevisionInput.class);
     return fields.row("createRevision",service.createRevision(ctx(r),id,i),"revision.");
 }
 @PostMapping("/revisions/{id}/publish") @OperationBinding(id="ProductAttribute.publishRevision", reference=true, enforceDeclaredPermission = true) public Object publish(HttpServletRequest r,@PathVariable String id,@RequestParam java.util.Map<String,String> query){service.publishRevision(ctx(r),id,fields.version("publishRevision",query,""));return fields.row("publishRevision",java.util.Map.of("ok",true),"");}
 @PostMapping("/revisions/{id}/options") @OperationBinding(id="ProductAttribute.createOption", reference=true, enforceDeclaredPermission = true) public Object option(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var i=fields.input("createOption",body,"revision.options.",java.util.Set.of("version"),OptionInput.class);
     return fields.row("createOption",service.createOption(ctx(r),id,i),"revision.options.");
 }

 /** 读取属性固定修订列表。 */
 @GetMapping("/{id}/revisions")
 @OperationBinding(id="ProductAttribute.readRevisions", reference=true, enforceDeclaredPermission = true)
 public Object revisions(HttpServletRequest r,@PathVariable String id){return fields.rows("readRevisions",(java.util.List<?>)service.revisions(ctx(r),id),"revision.");}
 /** 读取固定修订枚举选项。 */
 @GetMapping("/revisions/{id}/options")
 @OperationBinding(id="ProductAttribute.readOptions", reference=true, enforceDeclaredPermission = true)
 public Object options(HttpServletRequest r,@PathVariable String id){return fields.rows("readOptions",(java.util.List<?>)service.options(ctx(r),id),"revision.options.");}

 /** 固定属性配置维护命令，可信租户、独立权限、当前父CAS与四审计同事务。 */
 @PutMapping("/groups/{id}")
 @OperationBinding(id="ProductAttribute.updateGroup", reference=true, enforceDeclaredPermission = true)
 public void updateGroup(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("updateGroup",body,"group.",GroupInput.class);
     service.updateGroup(ctx(r),id,input);
 }

 /** 固定属性配置维护命令，可信租户、独立权限、当前父CAS与四审计同事务。 */
 @PutMapping("/{id}")
 @OperationBinding(id="ProductAttribute.update", reference=true, enforceDeclaredPermission = true)
 public void update(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("update",body,"",AttributeInput.class);
     service.updateAttribute(ctx(r),id,input);
 }

 /** 固定属性配置维护命令，可信租户、独立权限、当前父CAS与四审计同事务。 */
 @PutMapping("/groups/{id}/status")
 @OperationBinding(id="ProductAttribute.setGroupStatus", reference=true, enforceDeclaredPermission = true)
 public void groupStatus(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("setGroupStatus",body,"group.",com.appnexus.masterdata.api.product.ProductCatalogData.Status.class);
     service.setStatus(ctx(r),id,input,true);
 }

 /** 固定属性配置维护命令，可信租户、独立权限、当前父CAS与四审计同事务。 */
 @PutMapping("/{id}/status")
 @OperationBinding(id="ProductAttribute.setStatus", reference=true, enforceDeclaredPermission = true)
 public void status(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("setStatus",body,"",com.appnexus.masterdata.api.product.ProductCatalogData.Status.class);
     service.setStatus(ctx(r),id,input,false);
 }

 /** 退役保留发布正文，旧商品继续可读。 */
 @PostMapping("/revisions/{id}/retire")
 @OperationBinding(id="ProductAttribute.retireRevision", reference=true, enforceDeclaredPermission = true)
 public void retire(HttpServletRequest r,@PathVariable String id,@RequestParam java.util.Map<String,String> query){service.retireRevision(ctx(r),id,fields.version("retireRevision",query,""));}

 /** 编辑未发布草稿；所有发布正文由服务端拒绝改写。 */
 @PutMapping("/revisions/{id}")
 @OperationBinding(id="ProductAttribute.updateRevision", reference=true, enforceDeclaredPermission = true)
 public void updateRevision(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("updateRevision",body,"revision.",RevisionInput.class);
     service.updateRevision(ctx(r),id,input);
 }
 private static VerifiedTenantContext ctx(HttpServletRequest r){Object v=r.getAttribute(VerifiedTenantContext.class.getName());if(!(v instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");return c;}
}