package com.appnexus.platform.appapi.businessobject;
import com.appnexus.platform.businessobject.CodingFieldModels;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import tools.jackson.databind.json.JsonMapper;
import com.appnexus.contracts.businessobject.BusinessObjects.*;

import com.appnexus.platform.businessobject.CodingManagement;

import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.workflow.WorkflowContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 编码 HTTP 适配；配置与普通业务协助使用不同授权路径，所有写入沿用宿主会话和 CSRF。 */
@RestController
public final class CodingController {
  private final CodingManagement service;
  private final JsonMapper json;
  /** @param service 受权编码用例 @param json 应用请求映射器 */
  public CodingController(CodingManagement service,JsonMapper json){this.service=service;this.json=json;}
  /** 规则独立目录，读取与追加版本均由统一规则权限准入。 */
  @OperationBinding(id="CodingRule.list",reference=true)
  @GetMapping("/api/coding-rules")
  public Object rules(HttpServletRequest r){return reply(()->CodingFieldModels.project(CodingFieldModels.RULE,"list",service.rules(context(r))));}
  /** 追加固定规则版本，不允许原地修改已存在版本。 */
  @OperationBinding(id="CodingRule.save",reference=true)
  @PutMapping("/api/coding-rules/{key}")
  public Object saveRule(HttpServletRequest r,@PathVariable String key,@RequestBody Map<String,Object> body){return reply(()->{service.saveRule(context(r),key,bind(CodingFieldModels.RULE,body,CodingManagement.RuleInput.class));return Map.of();});}
  /** 绑定候选复用对象配置授权，不能据此修改规则。 */
  @OperationBinding(id="CodingEncoder.ruleOptions",reference=true)
  @GetMapping("/api/business-objects/{type}/coding-rules")
  public Object ruleOptions(HttpServletRequest r,@PathVariable String type){return reply(()->CodingFieldModels.project(CodingFieldModels.ENCODER,"ruleOptions",service.ruleOptions(context(r),type)));}
  /** 配置列表只对租户配置管理人员开放，原操作声明由 Provider 唯一维护。 */
  @OperationBinding(id="CodingEncoder.list",reference=true)
  @GetMapping("/api/business-objects/{type}/encoders")
  public Object list(HttpServletRequest r,@PathVariable String type){return reply(()->CodingFieldModels.project(CodingFieldModels.ENCODER,"list",service.configurations(context(r),type)));}
  /** 保存只接受规则和版本，不接受客户端租户及审计信息。 */
  @OperationBinding(id="CodingEncoder.save",reference=true)
  @PutMapping("/api/business-objects/{type}/encoders/{key}")
  public Object save(HttpServletRequest r,@PathVariable String type,@PathVariable String key,@RequestBody Map<String,Object> body){return reply(()->{service.save(context(r),type,key,bind(CodingFieldModels.ENCODER,body,CodingManagement.Input.class));return Map.of();});}
  /** 动态协助读取由字段声明派生目标对象操作权限；不能要求普通用户具备编码器管理权。 */
  @com.appnexus.contracts.operation.OperationBinding(id="CodingEncoder.fieldOptions", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @GetMapping("/api/business-objects/{type}/coding-options")
  public Object options(HttpServletRequest r,@PathVariable String type,@RequestParam String field){return reply(()->CodingFieldModels.project(CodingFieldModels.ENCODER,"fieldOptions",service.options(context(r),type,field)));}
  /**
   * 发号为显式写操作，不能通过 GET 或打开页面触发。
   * @param r Idempotency-Key 为本次操作 UUID；重试必须显式复用，服务端始终重新鉴权
   */
  @com.appnexus.contracts.operation.OperationBinding(id="CodingEncoder.issue", reference=true, eligibility=com.appnexus.contracts.operation.OperationBinding.Eligibility.OBJECT)
  @PostMapping("/api/business-objects/{type}/encoders/{key}/issue")
  public Object issue(HttpServletRequest r,@PathVariable String type,@PathVariable String key,@RequestBody(required=false) Map<String,Object> body){return reply(()->{
    var access=CodingFieldModels.ENCODER.operations().get("issue");if(body!=null&&!access.accepts(body,""))throw new IllegalArgumentException("编码发放不接受业务字段");
    var c=context(r);String request=r.getHeader("Idempotency-Key");UUID.fromString(request);
    return access.project(Map.of("code",service.issue(new Context(c.tenantId(),c.actorId(),request),type,key)),"issue.");
  });}
  private <T> T bind(ObjectFieldModel model,Map<String,Object> body,Class<T> type){
    if(!model.operations().get("save").accepts(body,""))throw new IllegalArgumentException("编码配置字段越界");
    try{return json.convertValue(body,type);}
    catch(tools.jackson.core.JacksonException failure){throw new IllegalArgumentException("编码参数类型错误",failure);}
  }
  private Context context(HttpServletRequest r){if(!(r.getAttribute(WorkflowContext.class.getName()) instanceof WorkflowContext c))throw new SecurityException();return new Context(c.tenantId(),c.actorId(),c.requestId());}
  private Object reply(Supplier<Object> action){
    try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get());}
    catch(Rejection e){return problem(e.status(),e.getMessage());}
    catch(SecurityException e){return problem(403,"CODING_ACCESS_DENIED");}
    catch(IllegalArgumentException|NullPointerException|java.time.DateTimeException e){return problem(400,"CODING_INPUT_INVALID");}
  }
  private Object problem(int status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(Map.of("status",status,"code",code));}
}
