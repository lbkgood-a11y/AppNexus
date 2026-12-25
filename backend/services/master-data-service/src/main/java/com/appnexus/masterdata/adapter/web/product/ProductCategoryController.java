package com.appnexus.masterdata.adapter.web.product;
import com.appnexus.masterdata.api.product.*;

import com.appnexus.contracts.operation.*;
import com.appnexus.masterdata.api.masterdata.MasterData.Rejection;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import static com.appnexus.masterdata.api.product.ProductCatalogData.*;

/** 商品分类固定接口；身份只取宿主可信上下文，写入沿宿主Cookie/CSRF链。 */
@RestController
@RequestMapping("/api/master-data/product-category")

public final class ProductCategoryController {
  private final ProductCatalogManagement service;
  /** @param service 负责租户隔离、授权、事务与CAS的领域服务 */
  private final CatalogFieldProjection fields;
  /** @param service 受权商品配置用例 @param declaration 分类唯一声明 @param json 应用映射器 */
  public ProductCategoryController(ProductCatalogManagement service, ProductCategoryDeclaration declaration,tools.jackson.databind.json.JsonMapper json){
    this.service=service;this.fields=new CatalogFieldProjection(declaration.fieldModel().orElseThrow(),json);
  }
  /** 查询分页；关键词最多200字符，页码默认1，每页默认20且范围1至100。 */
  @GetMapping
  @OperationBinding(id="ProductCategory.list", reference=true, enforceDeclaredPermission = true)
  public Object list(HttpServletRequest request,@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String parentId){
    var result=service.categories(context(request),parentId,keyword,page,size);return fields.page("list",result.rows(),result.total(),"");
  }
  /** 新增档案，编码同租户唯一，不接受审计或身份。 */
  @PostMapping
  @OperationBinding(id="ProductCategory.create", reference=true, enforceDeclaredPermission = true)
  public Object create(HttpServletRequest request,@RequestBody java.util.Map<String,Object> body){
    var input=fields.input("create",body,"",CategoryInput.class);
    return fields.row("create",service.createCategory(context(request),input),"");
  }
  /** 修改档案，使用当前version，编码不允许修改。 */
  @PutMapping("/{id}")
  @OperationBinding(id="ProductCategory.update", reference=true, enforceDeclaredPermission = true)
  public Object update(HttpServletRequest request,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
    var input=fields.input("update",body,"",CategoryInput.class);
    return fields.row("update",service.updateCategory(context(request),id,input),"");
  }
  /** 独立启停，CAS失败不推进正文或审计。 */
  @PutMapping("/{id}/status")
  @OperationBinding(id="ProductCategory.setStatus", reference=true, enforceDeclaredPermission = true)
  public Object status(HttpServletRequest request,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
    var input=fields.input("setStatus",body,"",Status.class);
    return fields.row("setStatus",service.statusCategory(context(request),id,input),"");
  }

  /** 发布四槽明确完整的不可变配置，SPEC为空；服务单位规则必填。 */
  @PostMapping("/{id}/configurations")
  @OperationBinding(id="ProductCategory.publishConfiguration", reference=true, enforceDeclaredPermission = true)
  public Object publish(HttpServletRequest request,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
    var input=fields.input("publishConfiguration",body,"configuration.",java.util.Set.of("version"),Publish.class);
    return fields.row("publishConfiguration",service.publish(context(request),id,input),"configuration.");
  }
  /** 固定版本读取，不重新解析当前指针。 */
  @GetMapping("/{id}/configurations/{configId}")
  @OperationBinding(id="ProductCategory.readConfiguration", reference=true, enforceDeclaredPermission = true)
  public Object configuration(HttpServletRequest request,@PathVariable String id,@PathVariable String configId){return fields.row("readConfiguration",service.configuration(context(request),id,configId),"configuration.");}

  private static VerifiedTenantContext context(HttpServletRequest request){
    Object value=request.getAttribute(VerifiedTenantContext.class.getName());
    if(!(value instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");return c;
  }
}
