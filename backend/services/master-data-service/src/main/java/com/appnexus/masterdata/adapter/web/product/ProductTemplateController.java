package com.appnexus.masterdata.adapter.web.product;
import com.appnexus.masterdata.api.product.ProductCatalogData;
import com.appnexus.masterdata.api.masterdata.MasterData;
import com.appnexus.masterdata.api.product.*;
import com.appnexus.contracts.operation.*;import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;import com.appnexus.platform.tenant.VerifiedTenantContext;import jakarta.servlet.http.HttpServletRequest;import org.springframework.web.bind.annotation.*;import static com.appnexus.masterdata.api.product.ProductTemplateData.*;
/** 商品属性模板固定接口；发布版本后模板项不可编辑。 */
@RestController @RequestMapping("/api/master-data/product-template")

public final class ProductTemplateController {
 private final ProductTemplateManagement service; private final CatalogFieldProjection fields;
 /** @param service 商品配置用例 @param declaration 当前对象唯一字段声明 @param json 应用 JSON 映射器 */
 public ProductTemplateController(ProductTemplateManagement service,ProductTemplateDeclaration declaration,tools.jackson.databind.json.JsonMapper json){this.service=service;this.fields=new CatalogFieldProjection(declaration.fieldModel().orElseThrow(),json);}
 @RecordAuditSource(table="md_product_template") @GetMapping @OperationBinding(id="ProductTemplate.list", reference=true, enforceDeclaredPermission = true) public Object list(HttpServletRequest r){return fields.rows("list",(java.util.List<?>)service.list(ctx(r)),"");}
 @PostMapping @OperationBinding(id="ProductTemplate.create", reference=true, enforceDeclaredPermission = true) public Object create(HttpServletRequest r,@RequestBody java.util.Map<String,Object> body){
     var i=fields.input("create",body,"",TemplateInput.class);
     return fields.row("create",service.create(ctx(r),i),"");
 }
 @PostMapping("/{id}/versions") @OperationBinding(id="ProductTemplate.createVersion", reference=true, enforceDeclaredPermission = true) public Object version(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var i=fields.input("createVersion",body,"release.",java.util.Set.of("version"),VersionInput.class);
     return fields.aliasedRow("createVersion",service.createVersion(ctx(r),id,i),"release.",java.util.Map.of("version","versionNo"));
 }
 @PostMapping("/versions/{id}/publish") @OperationBinding(id="ProductTemplate.publish", reference=true, enforceDeclaredPermission = true) public Object publish(HttpServletRequest r,@PathVariable String id,@RequestParam java.util.Map<String,String> query){service.publish(ctx(r),id,fields.version("publish",query,""));return fields.row("publish",java.util.Map.of("ok",true),"");}

 /** 读取模板历史版本。 */
 @GetMapping("/{id}/versions")
 @OperationBinding(id="ProductTemplate.readVersions", reference=true, enforceDeclaredPermission = true)
 public Object versions(HttpServletRequest r,@PathVariable String id){return fields.rows("readVersions",(java.util.List<?>)service.versions(ctx(r),id),"release.");}
 /** 读取固定版本模板项。 */
 @GetMapping("/versions/{id}/items")
 @OperationBinding(id="ProductTemplate.readItems", reference=true, enforceDeclaredPermission = true)
 public Object items(HttpServletRequest r,@PathVariable String id){return ((java.util.List<?>)service.items(ctx(r),id)).stream().map(row->fields.aliasedRow("readItems",row,"release.items.",java.util.Map.of("requiredFlag","required"))).toList();}

 /** 名称维护不改变已发布正文。 */
 @PutMapping("/{id}")
 @OperationBinding(id="ProductTemplate.update", reference=true, enforceDeclaredPermission = true)
 public void update(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("update",body,"",TemplateInput.class);
     service.update(ctx(r),id,input);
 }
 /** 停用阻止新选，不破坏旧引用。 */
 @PutMapping("/{id}/status")
 @OperationBinding(id="ProductTemplate.setStatus", reference=true, enforceDeclaredPermission = true)
 public void status(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("setStatus",body,"",ProductCatalogData.Status.class);
     service.status(ctx(r),id,input);
 }
 /** 发布版本退役，保留原定义解释。 */
 @PostMapping("/versions/{id}/retire")
 @OperationBinding(id="ProductTemplate.retire", reference=true, enforceDeclaredPermission = true)
 public void retire(HttpServletRequest r,@PathVariable String id,@RequestParam java.util.Map<String,String> query){service.retire(ctx(r),id,fields.version("retire",query,""));}

 /** 全量编辑未发布版本；父CAS和草稿状态防止发布竞态。 */
 @PutMapping("/versions/{id}")
 @OperationBinding(id="ProductTemplate.updateVersion", reference=true, enforceDeclaredPermission = true)
 public void updateVersion(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
     var input=fields.input("updateVersion",body,"release.",java.util.Set.of("version"),VersionInput.class);
     service.updateVersion(ctx(r),id,input);
 }
 private static VerifiedTenantContext ctx(HttpServletRequest r){Object v=r.getAttribute(VerifiedTenantContext.class.getName());if(!(v instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");return c;}
}