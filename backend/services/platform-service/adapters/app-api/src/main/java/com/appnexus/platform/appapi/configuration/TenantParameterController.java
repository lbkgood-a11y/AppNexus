package com.appnexus.platform.appapi.configuration;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.platform.security.*;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 租户非敏感参数入口，身份来自统一上下文，禁止请求体指定租户或操作者。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/api/configuration/parameters")
public class TenantParameterController {
    private final TenantParameters parameters;
    private final JsonMapper json;
    /** @param parameters 受租户授权的参数用例 @param json 应用 HTTP 映射器 */
    public TenantParameterController(TenantParameters parameters,JsonMapper json){this.parameters=parameters;this.json=json;}
    /** 修改明确受控配置，version 首次 -1、后续为当前版本。 */
    public record Change(String value,int version){}
    /** 有效成员读取非敏感展示参数；不授予维护能力。 */
    @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_parameter",key="parameter_key",id="key",binaryKey=false)
 @com.appnexus.contracts.operation.OperationBinding(id="TenantParameter.list", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
 @GetMapping ResponseEntity<List<Map<String,Object>>> list(HttpServletRequest request){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(parameters.list(context(request)).stream().map(row->result("list",row)).toList());}
    /** 使用租户参数独立维护权限，不能通过通用配置任意修改安全参数。 */

 @com.appnexus.contracts.operation.OperationBinding(id="TenantParameter.save", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/{key}")
    ResponseEntity<Map<String,Object>> save(HttpServletRequest request,@PathVariable String key,@RequestBody Map<String,Object> body){
        if(!TenantParameterDeclaration.access("save").accepts(body,""))throw invalid();
        Change input;
        try{input=json.convertValue(body,Change.class);}
        catch(IllegalArgumentException | tools.jackson.core.JacksonException failure){throw invalid();}
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result("save",parameters.save(context(request),key,input.value(),input.version())));
    }
    private Map<String,Object> result(String operation,TenantParameters.Parameter parameter){
        return TenantParameterDeclaration.access(operation).project(json.convertValue(parameter,Map.class),"");
    }
    private org.springframework.web.ErrorResponseException invalid(){
        return AccountSettingsController.problem(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","租户参数字段无效");
    }
    private VerifiedTenantContext context(HttpServletRequest request){if(!(request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext value))throw AccountSettingsController.problem(HttpStatus.CONFLICT,"TENANT_REQUIRED","请选择有效租户");return value;}
}
