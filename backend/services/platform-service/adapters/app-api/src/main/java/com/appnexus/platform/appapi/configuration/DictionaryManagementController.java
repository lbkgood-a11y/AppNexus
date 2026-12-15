package com.appnexus.platform.appapi.configuration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.security.*;

import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.configuration.DictionaryManagementException;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 租户字典 HTTP 入口；租户和成员只取自服务端验证上下文，禁止客户端指定。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/api/configuration/dictionaries")
public class DictionaryManagementController {
 private final DictionaryManagement dictionaries;
 private final com.appnexus.platform.authorization.AccessAuthorization authorization;
 private final com.appnexus.platform.security.OperationFieldPayloads fields;
 public DictionaryManagementController(DictionaryManagement dictionaries,com.appnexus.platform.authorization.AccessAuthorization authorization,
        BusinessDictionaryDeclaration declaration,tools.jackson.databind.json.JsonMapper json){
     this.dictionaries=dictionaries;this.authorization=authorization;
     this.fields=new com.appnexus.platform.security.OperationFieldPayloads(declaration.fieldModel().orElseThrow(),json);
 }
 /** 创建字典请求；编码在创建后不可修改。 */
 public record DictionaryCreate(String code,String name,String description,int sortOrder){DictionaryManagement.CreateDictionary command(){return new DictionaryManagement.CreateDictionary(code,name,description,sortOrder);}}
 /** 编辑字典请求，version 用于拒绝静默覆盖。 */
 public record DictionaryUpdate(String name,String description,DictionaryManagement.Status status,int sortOrder,long version){DictionaryManagement.UpdateDictionary command(){return new DictionaryManagement.UpdateDictionary(name,description,status,sortOrder,version);}}
 /** 创建字典项请求；value 是写入业务数据的稳定值。 */
 public record ItemCreate(UUID parentId,String code,String value,String name,String description,int sortOrder){DictionaryManagement.CreateItem command(){return new DictionaryManagement.CreateItem(parentId,code,value,name,description,sortOrder);}}
 /** 编辑字典项请求；编码和值不接受修改。 */
 public record ItemUpdate(UUID parentId,String name,String description,DictionaryManagement.Status status,int sortOrder,long version){DictionaryManagement.UpdateItem command(){return new DictionaryManagement.UpdateItem(parentId,name,description,status,sortOrder,version);}}


 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.list", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_dictionary")
 @GetMapping ResponseEntity<List<java.util.Map<String,Object>>> list(Authentication a,HttpServletRequest r){return ok(()->fields.rows("list",dictionaries.dictionaries(context(a,r)),""));}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.create", reference=true, enforceDeclaredPermission=true)
  @PostMapping ResponseEntity<java.util.Map<String,Object>> create(Authentication a,HttpServletRequest r,@RequestBody java.util.Map<String,Object> body){
    return ok(()->{var input=fields.bind("create",body,"",DictionaryCreate.class);
        return fields.row("create",dictionaries.createDictionary(context(a,r),input.command()),"");});
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.update", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/{dictionaryId}") ResponseEntity<java.util.Map<String,Object>> update(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId,@RequestBody java.util.Map<String,Object> body){
    return ok(()->{var input=fields.bind("update",body,"",DictionaryUpdate.class);
        return fields.row("update",dictionaries.updateDictionary(context(a,r),dictionaryId,input.command()),"");});
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.delete", reference=true, enforceDeclaredPermission=true)
  @DeleteMapping("/{dictionaryId}") ResponseEntity<Void> delete(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId,@RequestParam java.util.Map<String,String> query){return empty(()->dictionaries.deleteDictionary(context(a,r),dictionaryId,fields.version("delete",query,"")));}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.items", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_dictionary_item")
 @GetMapping("/{dictionaryId}/items") ResponseEntity<List<java.util.Map<String,Object>>> items(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId){return ok(()->fields.rows("items",dictionaries.items(context(a,r),dictionaryId),"item."));}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.lookup", reference=true, enforceDeclaredPermission=true)
  @GetMapping("/lookup/{code}") ResponseEntity<List<java.util.Map<String,Object>>> lookup(Authentication a,HttpServletRequest r,@PathVariable String code){return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(fields.rows("lookup",dictionaries.enabledItems(context(a,r),code),"item."));}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.createItem", reference=true, enforceDeclaredPermission=true)
  @PostMapping("/{dictionaryId}/items") ResponseEntity<java.util.Map<String,Object>> createItem(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId,@RequestBody java.util.Map<String,Object> body){
    return ok(()->{var input=fields.bind("createItem",body,"item.",ItemCreate.class);
        return fields.row("createItem",dictionaries.createItem(context(a,r),dictionaryId,input.command()),"item.");});
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.updateItem", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/{dictionaryId}/items/{itemId}") ResponseEntity<java.util.Map<String,Object>> updateItem(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId,@PathVariable UUID itemId,@RequestBody java.util.Map<String,Object> body){
    return ok(()->{var input=fields.bind("updateItem",body,"item.",ItemUpdate.class);
        return fields.row("updateItem",dictionaries.updateItem(context(a,r),dictionaryId,itemId,input.command()),"item.");});
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="BusinessDictionary.deleteItem", reference=true, enforceDeclaredPermission=true)
  @DeleteMapping("/{dictionaryId}/items/{itemId}") ResponseEntity<Void> deleteItem(Authentication a,HttpServletRequest r,@PathVariable UUID dictionaryId,@PathVariable UUID itemId,@RequestParam java.util.Map<String,String> query){return empty(()->dictionaries.deleteItem(context(a,r),dictionaryId,itemId,fields.version("deleteItem",query,"item.")));}

 /** 构造可信上下文；缺少租户选择时返回稳定冲突码而不是查询任意租户。 */
 private DictionaryManagement.Context context(Authentication a,HttpServletRequest request){if(!(request.getAttribute(com.appnexus.platform.tenant.VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext c))throw AccountSettingsController.problem(HttpStatus.CONFLICT,"TENANT_REQUIRED","请选择有效租户");return new DictionaryManagement.Context(UUID.fromString(a.getName()),c.tenantId(),c.memberId());}
 private <T> ResponseEntity<T> ok(Supplier<T> action){return result(()->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get()));}
 private ResponseEntity<Void> empty(Runnable action){return result(()->{action.run();return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();});}
 /** 错误响应隐藏 SQL 和跨租户数据存在性，仅暴露稳定业务码。 */
 private <T> ResponseEntity<T> result(Supplier<ResponseEntity<T>> action){try{return action.get();}catch(SecurityException denied){throw AccountSettingsController.problem(HttpStatus.FORBIDDEN,"DICTIONARY_MANAGEMENT_DENIED","无字典管理权限");}catch(DictionaryManagementException business){throw AccountSettingsController.problem(HttpStatus.CONFLICT,business.code(),business.getMessage());}catch(DuplicateKeyException duplicate){throw AccountSettingsController.problem(HttpStatus.CONFLICT,"DICTIONARY_CODE_CONFLICT","字典编码或值已存在");}catch(DataIntegrityViolationException conflict){throw AccountSettingsController.problem(HttpStatus.CONFLICT,"DICTIONARY_DATA_CONFLICT","字典数据约束已变化");}catch(IllegalArgumentException|NullPointerException invalid){throw AccountSettingsController.problem(HttpStatus.BAD_REQUEST,"INVALID_DICTIONARY_INPUT","字典参数不符合要求");}}
}
