package com.appnexus.platform.managementapi.administration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.security.*;

import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 平台受权管理固定租户集成主体；沿用平台 MFA、Cookie CSRF 和权威管理员复核。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.PLATFORM_ADMINISTRATION)
@RequestMapping("/bff/platform")
public class IntegrationClientController {
    private final IntegrationClients clients;
    private final tools.jackson.databind.json.JsonMapper json;
    /** @param clients 可信平台客户端管理用例 @param json 应用请求映射器 */
    public IntegrationClientController(IntegrationClients clients,tools.jackson.databind.json.JsonMapper json){this.clients=clients;this.json=json;}
    /** 非空 scopes 仅允许已发布外部操作；名称最长 100 字符。 */
    public record Creation(String name,Set<String> scopes){}
    /** version 为读取的非负版本，状态和权限同时完整覆盖。 */
    public record Change(int version,boolean enabled,Set<String> scopes){}
    /** 轮换必须匹配当前版本，不能盲目覆盖另一管理员的更改。 */
    public record Rotation(int version){}
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="IntegrationClient.list",reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="integration_client",binaryKey=false,managedTenant="tenant")
 @GetMapping("/tenants/{tenant}/clients")
    ResponseEntity<List<Map<String,Object>>> list(Authentication auth,@PathVariable UUID tenant){return ok(clients.list(UUID.fromString(auth.getName()),tenant).stream().map(client->view("list",client)).toList());}
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="IntegrationClient.create",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/tenants/{tenant}/clients")
    ResponseEntity<SensitiveResponse> create(Authentication auth,@PathVariable UUID tenant,@RequestBody Map<String,Object> raw){
        var input=bind("create",raw,Creation.class);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(receipt("create",clients.create(UUID.fromString(auth.getName()),tenant,input.name(),input.scopes())));
    }
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="IntegrationClient.update",reference=true, enforceDeclaredPermission=true)
  @PutMapping("/clients/{id}")
    ResponseEntity<Map<String,Object>> update(Authentication auth,@PathVariable String id,@RequestBody Map<String,Object> raw){var input=bind("update",raw,Change.class);return ok(view("update",clients.update(UUID.fromString(auth.getName()),id,input.version(),input.enabled(),input.scopes())));}
    /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
    @com.appnexus.contracts.operation.OperationBinding(id="IntegrationClient.rotate",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/clients/{id}/secret-rotation")
    ResponseEntity<SensitiveResponse> rotate(Authentication auth,@PathVariable String id,@RequestBody Map<String,Object> raw){var input=bind("rotate",raw,Rotation.class);return ok(receipt("rotate",clients.rotate(UUID.fromString(auth.getName()),id,input.version())));}
    private <T> T bind(String operation,Map<String,Object> body,Class<T> type){
        if(!IntegrationClientDeclaration.access(operation).accepts(body,""))throw invalid();
        try{return json.convertValue(body,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw invalid();}
    }
    private static org.springframework.web.ErrorResponseException invalid(){
        return AccountSettingsController.problem(HttpStatus.BAD_REQUEST,"INVALID_INTEGRATION_INPUT","集成客户端字段无效");
    }
    private Map<String,Object> view(String operation,IntegrationClients.View value){
        return IntegrationClientDeclaration.access(operation).project(json.convertValue(value,Map.class),"");
    }
    private SensitiveResponse receipt(String operation,IntegrationClients.Created created){
        Map<String,Object> out=new LinkedHashMap<>();out.put("client",view(operation,created.client()));
        if(IntegrationClientDeclaration.access(operation).readable().contains("secret"))out.put("secret",created.secret());
        return new SensitiveResponse(out);
    }
    private <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
}
