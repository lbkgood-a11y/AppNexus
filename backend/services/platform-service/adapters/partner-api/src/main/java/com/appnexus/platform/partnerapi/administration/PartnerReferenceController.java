package com.appnexus.platform.partnerapi.administration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.security.*;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.configuration.PartnerReferences;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.web.bind.annotation.*;
/** 合作方引用 HTTP 映射；只调用公开用例，不直接调用 Mapper 或编排业务事务。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/v1/dictionary-item-references")
public class PartnerReferenceController {
 private final PartnerReferences references;
 private final com.appnexus.contracts.businessobject.ObjectFieldModel fields;
 /** @param references 同事务完成引用与幂等登记的公开用例 @param declaration 当前对象唯一字段声明 */
 public PartnerReferenceController(PartnerReferences references, DictionaryItemReferenceDeclaration declaration){this.references=references;this.fields=declaration.fieldModel().orElseThrow();}
 /** @param key 16–128位幂等键 @param input 受控字典业务值 @param auth 权威机密客户端身份 @return 201及稳定引用标识 */
 @OperationBinding(id="DictionaryItemReference.create", reference=true, eligibility=OperationBinding.Eligibility.OBJECT)
 @PostMapping
 public ResponseEntity<Map<String,Object>> create(@RequestHeader("Idempotency-Key") String key,
         @RequestBody Map<String,String> input, BearerTokenAuthentication auth) {
     try {
         var caller = context(auth);
         if (!fields.operations().get("create").writable().containsAll(input.keySet())) {
             throw new PartnerReferences.Rejection(400, "INVALID_PARTNER_INPUT");
         }
         var creation = new PartnerReferences.Creation(input.get("dictionaryCode"), input.get("itemValue"),
                 input.get("referenceKey"));
         var result = references.create(caller, key, creation);
         return ResponseEntity.created(java.net.URI.create("/v1/dictionary-item-references/" + result.id()))
                 .cacheControl(CacheControl.noStore()).body(project("create", result));
     } catch (PartnerReferences.Rejection rejected) {
         throw problem(rejected);
     }
 }
 /** @param id 对外引用UUID @param auth 权威客户端身份 @return 当前客户端与租户自己的引用 */
 @OperationBinding(id="DictionaryItemReference.read", reference=true, eligibility=OperationBinding.Eligibility.OBJECT)
 @GetMapping("/{id}") public ResponseEntity<Map<String,Object>> get(@PathVariable UUID id,BearerTokenAuthentication auth){try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(project("read",references.get(context(auth),id)));}catch(PartnerReferences.Rejection rejected){throw problem(rejected);}}
 /** 仅在用例完成客户端与租户授权后按本操作的可读字段投影。 */
 private Map<String,Object> project(String operation, PartnerReferences.Reference result) {
     Map<String,Object> output = new LinkedHashMap<>();
     output.put("id", result.id());
     output.put("referenceKey", result.referenceKey());
     output.keySet().retainAll(fields.operations().get(operation).readable());
     return output;
 }
 private PartnerReferences.Context context(BearerTokenAuthentication auth){if(auth.getAuthorities().stream().noneMatch(value->value.getAuthority().equals(DictionaryItemReferenceDeclaration.REQUIRED_AUTHORITY)))throw AccountSettingsController.problem(HttpStatus.FORBIDDEN,"PARTNER_SCOPE_REQUIRED","客户端未获得此操作授权");return new PartnerReferences.Context((String)auth.getTokenAttributes().get("clientId"),(String)auth.getTokenAttributes().get("tenantId"),auth.getTokenAttributes().get("authorityVersion"));}
 private org.springframework.web.ErrorResponseException problem(PartnerReferences.Rejection rejected){String text=switch(rejected.code()){case "INVALID_PARTNER_INPUT"->"引用登记参数不正确";case "INVALID_CLIENT_AUTHORITY"->"客户端授权已失效";case "IDEMPOTENCY_CONFLICT"->"相同幂等键不能用于不同请求";case "DICTIONARY_ITEM_UNAVAILABLE"->"字典项不存在或不可用";default->"引用登记不存在";};return AccountSettingsController.problem(HttpStatus.valueOf(rejected.status()),rejected.code(),text);}
}
