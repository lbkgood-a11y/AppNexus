package com.appnexus.masterdata.adapter.web.product;
import com.appnexus.masterdata.api.product.*;
import com.appnexus.contracts.operation.*;
import com.appnexus.masterdata.api.masterdata.MasterData;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
/** 现有单位对象下的换算操作，沿用Cookie/CSRF及可信租户，不登记第二套单位对象。 */
@RestController @RequestMapping("/api/master-data/product-unit/conversions")
public final class ProductUnitConversionController {
 private final com.appnexus.masterdata.api.product.UnitConversions service;
 /** @param service 精确数值、租户、同维度约束及事务执行器 */
 private final CatalogFieldProjection fields;
 public ProductUnitConversionController(com.appnexus.masterdata.api.product.UnitConversions service,ProductUnitDeclaration declaration,tools.jackson.databind.json.JsonMapper json){this.service=service;this.fields=new CatalogFieldProjection(declaration.fieldModel().orElseThrow(),json);}
 /** 查询本租户关系及标准四审计投影。 */
 @GetMapping @RecordAuditSource(table="md_product_unit_conversion")
 @OperationBinding(id="ProductUnit.listConversions", reference=true, enforceDeclaredPermission = true)
 public Object list(HttpServletRequest r){return fields.rows("listConversions",(java.util.List<?>)service.list(context(r)),"conversion.");}
 /** 创建不可变系数关系，不自动补反向关系。
  * @param r 含服务端可信租户上下文的请求，Cookie 写入由宿主验证 CSRF
  * @param i 完整公开输入，系数最多18位整数和12位小数，不接受租户或审计字段
  * @return 新关系标识，数据库冲突保持原业务码
  */
 @PostMapping @OperationBinding(id="ProductUnit.createConversion", reference=true, enforceDeclaredPermission = true)
 public Object create(HttpServletRequest r,@RequestBody java.util.Map<String,Object> body){
    var i=fields.input("createConversion",body,"conversion.",com.appnexus.masterdata.api.product.UnitConversions.Input.class);
    return fields.row("createConversion",service.create(context(r),i),"conversion.");
 }
 /** 当前关系CAS启停，创建审计不变。
  * @param r 含可信主体的请求
  * @param id 当前租户关系 UUID
  * @param i 显式目标状态与读取的非负版本，冲突禁止覆盖
  * @return 成功结果；启用重新校验两端单位和反向关系
  */
 @PutMapping("/{id}/status") @OperationBinding(id="ProductUnit.setConversionStatus", reference=true, enforceDeclaredPermission = true)
 public Object status(HttpServletRequest r,@PathVariable String id,@RequestBody java.util.Map<String,Object> body){
    var i=fields.input("setConversionStatus",body,"conversion.",com.appnexus.masterdata.api.product.UnitConversions.Status.class);
    return fields.row("setConversionStatus",service.status(context(r),id,i),"conversion.");
 }
 /** 只读计算，数量必须为十进制字符串；返回精确值及展示舍入值。 */
 @GetMapping("/{id}/calculate") @OperationBinding(id="ProductUnit.calculateConversion", reference=true, enforceDeclaredPermission = true)
 public Object calculate(HttpServletRequest r,@PathVariable String id,@RequestParam String quantity){return fields.row("calculateConversion",service.calculate(context(r),id,quantity),"calculation.");}
 private static VerifiedTenantContext context(HttpServletRequest r){Object v=r.getAttribute(VerifiedTenantContext.class.getName());if(!(v instanceof VerifiedTenantContext c))throw new MasterData.Rejection(403,"MASTER_DATA_DENIED");return c;}
}
